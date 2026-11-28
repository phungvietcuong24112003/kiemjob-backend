package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.ai.util.AiTextSanitizer;
import com.kiemjob.backend.dto.ai.matching.PythonMatchRequest;
import com.kiemjob.backend.dto.ai.matching.PythonMatchResponse;
import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.ai.PythonMatchingClient;
import com.kiemjob.backend.service.cvparser.RuleBasedCvAnalysisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CvJobMatchServiceTest {

    @Mock private ApplicationRepository applicationRepository;
    @Mock private CvJobMatchRepository cvJobMatchRepository;
    @Mock private CvAnalysisRepository cvAnalysisRepository;
    @Mock private JobDetailRepository jobDetailRepository;
    @Mock private JobSkillRepository jobSkillRepository;
    @Mock private JobPostSpecializationRepository jobPostSpecializationRepository;
    @Mock private CurrentUserService currentUserService;
    @Mock private CvOwnershipService cvOwnershipService;
    @Mock private RuleBasedCvAnalysisService ruleBasedCvAnalysisService;
    @Mock private PythonMatchingClient pythonMatchingClient;
    @Mock private PlatformTransactionManager transactionManager;

    private ObjectMapper objectMapper;
    private CvJobMatchService cvJobMatchService;

    private Application app;
    private Cv cv;
    private JobPost jobPost;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        cvJobMatchService = new CvJobMatchService(
                applicationRepository,
                cvJobMatchRepository,
                cvAnalysisRepository,
                jobDetailRepository,
                jobSkillRepository,
                jobPostSpecializationRepository,
                currentUserService,
                cvOwnershipService,
                ruleBasedCvAnalysisService,
                pythonMatchingClient,
                objectMapper,
                transactionManager
        );

        cv = new Cv();
        cv.setId(10L);
        cv.setTitle("Java Backend CV");

        jobPost = new JobPost();
        jobPost.setId(20L);
        jobPost.setTitle("Backend Developer");
        jobPost.setEducationalRequirement("Không yêu cầu");

        app = new Application();
        app.setId(1L);
        app.setCv(cv);
        app.setJobPost(jobPost);
    }

    @Test
    @DisplayName("Cache hit từ PostgreSQL khi cv_hash, job_hash và algorithm_version khớp")
    void shouldReturnCachedMatchFromDatabaseWithoutCallingPython() {
        String cvText = "Nguyễn Văn A - Backend Developer với 1 năm kinh nghiệm Java, Spring Boot, PostgreSQL và REST API.";
        String expectedCvHash = AiTextSanitizer.sha256Hex(AiTextSanitizer.maskPii(cvText));
        String expectedJobHash = AiTextSanitizer.sha256Hex("Backend Developer|Không yêu cầu||||");

        when(applicationRepository.findById(1L)).thenReturn(Optional.of(app));
        when(ruleBasedCvAnalysisService.extractCvText(10L, cv)).thenReturn(cvText);
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(20L)).thenReturn(Collections.emptyList());
        when(jobSkillRepository.findByJobPost_IdOrderByIdAsc(20L)).thenReturn(Collections.emptyList());
        when(jobPostSpecializationRepository.findByJobPost_IdOrderBySpecialization_NameAsc(20L)).thenReturn(Collections.emptyList());

        PythonMatchResponse cachedPy = new PythonMatchResponse();
        cachedPy.setOverallScore(92);
        cachedPy.setSkillScore(100);
        cachedPy.setExperienceScore(88);
        cachedPy.setJobRelevanceScore(90);
        cachedPy.setTechnologyScore(80);
        cachedPy.setConfidence("high");
        cachedPy.setDataSufficiency("sufficient");
        cachedPy.setAnalysisSummary("Phù hợp cao");

        CvJobMatch existing = CvJobMatch.builder()
                .id(55L)
                .cv(cv)
                .jobPost(jobPost)
                .application(app)
                .status("SUCCESS")
                .overallScore((short) 92)
                .skillScore((short) 100)
                .experienceScore((short) 88)
                .jobRelevanceScore((short) 90)
                .technologyScore((short) 80)
                .confidence("high")
                .cvHash(expectedCvHash)
                .jobHash(expectedJobHash)
                .algorithmVersion(CvJobMatchService.CURRENT_ALGORITHM_VERSION)
                .resultJson(objectMapper.valueToTree(cachedPy))
                .build();

        when(cvJobMatchRepository.findByCv_IdAndJobPost_Id(10L, 20L)).thenReturn(Optional.of(existing));

        ApplicationAiScoreResponse res = cvJobMatchService.matchApplication(1L, false);

        assertThat(res.isCached()).isTrue();
        assertThat(res.getStatus()).isEqualTo("SUCCESS");
        assertThat(res.getOverallScore()).isEqualTo(92);
        assertThat(res.getJobRelevanceScore()).isEqualTo(90);
        verifyNoInteractions(pythonMatchingClient);
    }

    @Test
    @DisplayName("Gọi Python Matching Service và lưu PostgreSQL khi chưa có cache")
    void shouldCallPythonAndPersistMatchWhenCacheMiss() {
        String cvText = "Nguyễn Văn A - Backend Developer với 1 năm kinh nghiệm Java, Spring Boot, PostgreSQL và REST API.";
        when(applicationRepository.findById(1L)).thenReturn(Optional.of(app));
        when(ruleBasedCvAnalysisService.extractCvText(10L, cv)).thenReturn(cvText);
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(20L)).thenReturn(Collections.emptyList());
        when(jobSkillRepository.findByJobPost_IdOrderByIdAsc(20L)).thenReturn(Collections.emptyList());
        when(jobPostSpecializationRepository.findByJobPost_IdOrderBySpecialization_NameAsc(20L)).thenReturn(Collections.emptyList());
        when(cvJobMatchRepository.findByCv_IdAndJobPost_Id(10L, 20L)).thenReturn(Optional.empty());
        when(cvAnalysisRepository.findByCv_Id(10L)).thenReturn(Optional.empty());

        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(cvJobMatchRepository.save(any(CvJobMatch.class))).thenAnswer(inv -> {
            CvJobMatch m = inv.getArgument(0);
            if (m.getId() == null) {
                ReflectionTestUtils.setField(m, "id", 77L);
            }
            return m;
        });
        when(cvJobMatchRepository.findById(77L)).thenAnswer(inv -> Optional.of(
                CvJobMatch.builder().id(77L).cv(cv).jobPost(jobPost).application(app)
                        .status("PROCESSING").cvHash("h1").jobHash("h2")
                        .algorithmVersion(CvJobMatchService.CURRENT_ALGORITHM_VERSION).build()
        ));

        PythonMatchResponse pyRes = new PythonMatchResponse();
        pyRes.setOverallScore(95);
        pyRes.setSkillScore(100);
        pyRes.setExperienceScore(94);
        pyRes.setJobRelevanceScore(95);
        pyRes.setTechnologyScore(80);
        pyRes.setConfidence("high");
        pyRes.setDataSufficiency("sufficient");
        pyRes.setStrengths(List.of("Đáp ứng tốt"));
        pyRes.setAnalysisSummary("Phù hợp cao (95/100)");

        when(pythonMatchingClient.matchCvAndJob(any(PythonMatchRequest.class))).thenReturn(pyRes);

        ApplicationAiScoreResponse res = cvJobMatchService.matchApplication(1L, false);

        assertThat(res.isCached()).isFalse();
        assertThat(res.getStatus()).isEqualTo("SUCCESS");
        assertThat(res.getOverallScore()).isEqualTo(95);
        verify(pythonMatchingClient, times(1)).matchCvAndJob(any(PythonMatchRequest.class));
        verify(cvJobMatchRepository, times(2)).save(any(CvJobMatch.class));
    }
}
