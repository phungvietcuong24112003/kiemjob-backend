package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kiemjob.backend.dto.recommendation.RecommendedJobResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobRecommendationServiceTest {

    @Mock
    private JobPostRepository jobPostRepository;

    @Mock
    private JobAddressRepository jobAddressRepository;

    @Mock
    private JobSkillRepository jobSkillRepository;

    @Mock
    private CandidateRepository candidateRepository;

    @Mock
    private CandidateJobInteractionRepository interactionRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private CvRepository cvRepository;

    @Mock
    private CvAnalysisRepository cvAnalysisRepository;

    @InjectMocks
    private JobRecommendationService recommendationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Candidate candidate;
    private JobPost jobJava;
    private JobPost jobPython;
    private JobsCategory itCategory;
    private Company company;

    @BeforeEach
    void setUp() {
        company = new Company();
        ReflectionTestUtils.setField(company, "id", 10L);
        company.setName("Tech Corp");
        company.setStatus("approved");

        itCategory = new JobsCategory();
        ReflectionTestUtils.setField(itCategory, "id", 1L);
        itCategory.setName("Công nghệ thông tin");

        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 100L);
        candidate.setAccountId(200L);
        candidate.setProvinceId(1L); // Hà Nội

        jobJava = new JobPost();
        ReflectionTestUtils.setField(jobJava, "id", 10L);
        jobJava.setTitle("Senior Java Backend Engineer");
        jobJava.setStatus("open");
        jobJava.setCategory(itCategory);
        jobJava.setCompany(company);
        jobJava.setWorkingMode("hybrid");
        jobJava.setIsFeatured(true);
        jobJava.setSalaryMin(BigDecimal.valueOf(20000000));
        jobJava.setSalaryMax(BigDecimal.valueOf(35000000));
        jobJava.setPostedAt(LocalDateTime.now().minusDays(1));

        jobPython = new JobPost();
        ReflectionTestUtils.setField(jobPython, "id", 20L);
        jobPython.setTitle("Junior Python Data Analyst");
        jobPython.setStatus("open");
        jobPython.setCategory(itCategory);
        jobPython.setCompany(company);
        jobPython.setWorkingMode("onsite");
        jobPython.setIsFeatured(false);
        jobPython.setPostedAt(LocalDateTime.now().minusDays(3));
    }

    @Test
    @DisplayName("Cold Start: Khách chưa đăng nhập nhận danh sách việc làm với tin nổi bật điểm cao")
    void getRecommendedJobs_guestUser_coldStart() {
        when(jobPostRepository.findOpenJobsForRecommendation(any())).thenReturn(List.of(jobJava, jobPython));
        when(jobAddressRepository.findByJobPost_IdIn(any())).thenReturn(List.of());
        when(jobSkillRepository.findByJobPost_IdIn(any())).thenReturn(List.of());

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(null, PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(2);
        // Tin nổi bật jobJava (score 90) phải đứng trước jobPython (score 75)
        assertThat(page.getContent().get(0).getId()).isEqualTo(10L);
        assertThat(page.getContent().get(0).getMatchScore()).isGreaterThanOrEqualTo(85);
        assertThat(page.getContent().get(0).getMatchReasons()).contains("Việc làm nổi bật được nhiều ứng viên quan tâm");

        assertThat(page.getContent().get(1).getId()).isEqualTo(20L);
        assertThat(page.getContent().get(1).getMatchScore()).isEqualTo(75);
    }

    @Test
    @DisplayName("Cá nhân hóa: Ứng viên có CV Java được đề xuất việc làm Java với điểm số cao")
    void getRecommendedJobs_candidateWithCv_matchesJavaJob() {
        when(candidateRepository.findByAccountId(200L)).thenReturn(Optional.of(candidate));
        when(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(100L)).thenReturn(List.of());

        // Mock CV và CvAnalysis
        Cv cv = Cv.builder().id(500L).candidate(candidate).title("Java CV").build();
        when(cvRepository.findByCandidate_IdOrderByIdDesc(100L)).thenReturn(List.of(cv));

        ObjectNode parsedData = objectMapper.createObjectNode();
        ObjectNode searchProfile = parsedData.putObject("searchProfile");
        ArrayNode jobTitles = searchProfile.putArray("jobTitles");
        jobTitles.add("Java Developer");
        jobTitles.add("Backend Engineer");
        ArrayNode skills = searchProfile.putArray("skills");
        skills.add("Java");
        skills.add("Spring Boot");
        searchProfile.put("seniority", "senior");

        CvAnalysis analysis = CvAnalysis.builder()
                .id(1L)
                .cv(cv)
                .analysisStatus("completed")
                .parsedData(parsedData)
                .build();
        when(cvAnalysisRepository.findByCv_Id(500L)).thenReturn(Optional.of(analysis));
        when(interactionRepository.findTop50ByCandidate_IdOrderByCreatedAtDesc(100L)).thenReturn(List.of());

        when(jobPostRepository.findOpenJobsForRecommendation(any())).thenReturn(List.of(jobJava, jobPython));
        when(jobAddressRepository.findByJobPost_IdIn(any())).thenReturn(List.of());

        // Mock Skills cho jobJava
        Skill javaSkill = Skill.builder().id(1L).name("Java").build();
        JobSkill js = new JobSkill();
        js.setJobPost(jobJava);
        js.setSkill(javaSkill);
        when(jobSkillRepository.findByJobPost_IdIn(any())).thenReturn(List.of(js));

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(200L, PageRequest.of(0, 10));

        assertThat(page.getContent()).isNotEmpty();
        RecommendedJobResponse topJob = page.getContent().get(0);
        assertThat(topJob.getId()).isEqualTo(10L); // Java job
        assertThat(topJob.getMatchScore()).isGreaterThanOrEqualTo(70);
        assertThat(topJob.getMatchReasons().stream().anyMatch(r -> r.contains("kỹ năng") || r.contains("vị trí"))).isTrue();
    }

    @Test
    @DisplayName("Loại trừ công việc mà ứng viên đã nộp hồ sơ ứng tuyển")
    void getRecommendedJobs_excludesAlreadyAppliedJobs() {
        when(candidateRepository.findByAccountId(200L)).thenReturn(Optional.of(candidate));

        // Đã nộp hồ sơ vào jobJava (10L)
        Application app = new Application();
        app.setJobPost(jobJava);
        when(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(100L)).thenReturn(List.of(app));
        when(cvRepository.findByCandidate_IdOrderByIdDesc(100L)).thenReturn(List.of());
        when(interactionRepository.findTop50ByCandidate_IdOrderByCreatedAtDesc(100L)).thenReturn(List.of());

        when(jobPostRepository.findOpenJobsForRecommendation(any())).thenReturn(List.of(jobJava, jobPython));
        when(jobAddressRepository.findByJobPost_IdIn(any())).thenReturn(List.of());
        when(jobSkillRepository.findByJobPost_IdIn(any())).thenReturn(List.of());

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(200L, PageRequest.of(0, 10));

        // Chỉ còn jobPython, jobJava đã bị lọc bỏ
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(20L);
    }
}
