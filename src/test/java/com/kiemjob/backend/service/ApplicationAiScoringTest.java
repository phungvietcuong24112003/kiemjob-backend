package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.ai.cache.ApplicationAiScoreCache;
import com.kiemjob.backend.service.cvparser.ExperienceParser;
import com.kiemjob.backend.service.cvparser.RuleBasedCvAnalysisService;
import com.kiemjob.backend.service.cvparser.RuleBasedScoringEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApplicationAiScoringTest {

    @Mock
    private CvAnalysisRepository analysisRepository;
    @Mock
    private CvRepository cvRepository;
    @Mock
    private ApplicationRepository applicationRepository;
    @Mock
    private JobSkillRepository jobSkillRepository;
    @Mock
    private JobPostSpecializationRepository jobPostSpecializationRepository;
    @Mock
    private ApplicationAiScoreCache aiScoreCache;
    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private CvOwnershipService cvOwnershipService;
    @Mock
    private RuleBasedCvAnalysisService ruleBasedCvAnalysisService;
    @Mock
    private com.kiemjob.backend.service.ai.PythonCvCheckClient pythonCvCheckClient;
    @Mock
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    private CvAnalysisService cvAnalysisService;

    private Application sampleApp;
    private JobPost sampleJob;
    private Cv sampleCv;
    private Company sampleCompany;
    private Recruiter sampleRecruiter;

    @BeforeEach
    void setUp() {
        cvAnalysisService = new CvAnalysisService(
                analysisRepository,
                cvRepository,
                applicationRepository,
                jobSkillRepository,
                jobPostSpecializationRepository,
                aiScoreCache,
                currentUserService,
                cvOwnershipService,
                ruleBasedCvAnalysisService,
                pythonCvCheckClient,
                objectMapper
        );

        sampleCompany = new Company();
        ReflectionTestUtils.setField(sampleCompany, "id", 100L);
        sampleCompany.setName("Tech Corp");

        sampleJob = new JobPost();
        sampleJob.setId(200L);
        sampleJob.setTitle("Backend Java Developer");
        sampleJob.setCompany(sampleCompany);
        sampleJob.setEducationalRequirement("Đại học");

        Candidate candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 300L);
        candidate.setFullname("Nguyễn Văn An");

        sampleCv = new Cv();
        sampleCv.setId(400L);
        sampleCv.setTitle("Java Developer CV");
        sampleCv.setCandidate(candidate);

        sampleApp = new Application();
        sampleApp.setId(1L);
        sampleApp.setJobPost(sampleJob);
        sampleApp.setCv(sampleCv);

        sampleRecruiter = new Recruiter();
        ReflectionTestUtils.setField(sampleRecruiter, "id", 500L);
        sampleRecruiter.setCompanyId(100L);
    }

    @Test
    @DisplayName("Ném NOT_FOUND khi không tìm thấy đơn ứng tuyển")
    void shouldThrowNotFoundWhenApplicationDoesNotExist() {
        when(applicationRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> cvAnalysisService.scoreApplicationAgainstJob(999L))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Không tìm thấy hồ sơ ứng tuyển");
    }

    @Test
    @DisplayName("Ném FORBIDDEN khi recruiter khác công ty cố chấm điểm")
    void shouldThrowForbiddenWhenRecruiterBelongsToDifferentCompany() {
        when(applicationRepository.findById(1L)).thenReturn(Optional.of(sampleApp));
        when(currentUserService.isAdmin()).thenReturn(false);

        Recruiter otherRecruiter = new Recruiter();
        ReflectionTestUtils.setField(otherRecruiter, "id", 999L);
        otherRecruiter.setCompanyId(999L); // khác companyId 100L
        when(currentUserService.requireRecruiter()).thenReturn(otherRecruiter);

        assertThatThrownBy(() -> cvAnalysisService.scoreApplicationAgainstJob(1L))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("không có quyền");
    }

    @Test
    @DisplayName("Trả về trạng thái NO_TEXT khi CV không trích xuất được văn bản")
    void shouldReturnNoTextWhenCvTextIsEmpty() {
        when(applicationRepository.findById(1L)).thenReturn(Optional.of(sampleApp));
        when(currentUserService.isAdmin()).thenReturn(true);
        when(ruleBasedCvAnalysisService.extractCvText(400L, sampleCv)).thenReturn("");

        ApplicationAiScoreResponse response = cvAnalysisService.scoreApplicationAgainstJob(1L);

        assertThat(response.getStatus()).isEqualTo("NO_TEXT");
        assertThat(response.getSummary()).contains("Không trích xuất được văn bản");
    }

    @Test
    @DisplayName("Chấm điểm thành công bằng Rule-based và Weighted Matching")
    void shouldScoreSuccessfullyWithRuleBasedEngine() {
        when(applicationRepository.findById(1L)).thenReturn(Optional.of(sampleApp));
        when(currentUserService.isAdmin()).thenReturn(true);

        String cvText = "Ứng viên có 5 năm kinh nghiệm lập trình Java, Spring Boot, PostgreSQL.";
        when(ruleBasedCvAnalysisService.extractCvText(400L, sampleCv)).thenReturn(cvText);

        RuleBasedScoringEngine.ScoringResult scoringResult = new RuleBasedScoringEngine.ScoringResult(
                BigDecimal.valueOf(85), "CV tốt", 85, 80, 90, 85
        );
        RuleBasedCvAnalysisService.ParsedCvResult parsedCv = new RuleBasedCvAnalysisService.ParsedCvResult(
                List.of("java", "spring boot", "postgresql"),
                new ExperienceParser.ExperienceResult(5.0, true, "5 năm kinh nghiệm"),
                5.0,
                "dai_hoc",
                List.of("backend developer"),
                "senior",
                "hà nội",
                "it",
                "Ứng viên Backend có 5 năm kinh nghiệm",
                scoringResult,
                null
        );
        when(ruleBasedCvAnalysisService.parseCvText(eq(cvText), eq("Nguyễn Văn An"))).thenReturn(parsedCv);

        // Mock job skills
        Skill skill1 = new Skill();
        skill1.setName("Java");
        JobSkill js1 = new JobSkill();
        js1.setSkill(skill1);

        Skill skill2 = new Skill();
        skill2.setName("Spring Boot");
        JobSkill js2 = new JobSkill();
        js2.setSkill(skill2);

        when(jobSkillRepository.findByJobPost_IdOrderByIdAsc(200L)).thenReturn(List.of(js1, js2));

        ApplicationAiScoreResponse response = cvAnalysisService.scoreApplicationAgainstJob(1L);

        assertThat(response.getStatus()).isEqualTo("SUCCESS");
        assertThat(response.getOverallScore()).isGreaterThan(0);
        assertThat(response.getMatchedSkills()).contains("java", "spring boot");
        assertThat(response.getModel()).isEqualTo("rule-based-weighted");
    }
}
