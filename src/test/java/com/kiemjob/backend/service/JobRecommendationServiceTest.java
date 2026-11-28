package com.kiemjob.backend.service;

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
import static org.mockito.Mockito.verifyNoInteractions;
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
    private CandidateSearchHistoryRepository searchHistoryRepository;

    @InjectMocks
    private JobRecommendationService recommendationService;

    private Candidate candidate;
    private JobPost jobJava;
    private JobPost jobPython;
    private JobsCategory itCategory;
    private Company company;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(recommendationService, "searchHistoryRepository", searchHistoryRepository);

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
        candidate.setProvinceId(1L);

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
    @DisplayName("Khách chưa đăng nhập (accountId == null) -> trả về danh sách rỗng")
    void getRecommendedJobs_guestUser_returnsEmpty() {
        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(null, PageRequest.of(0, 10));

        assertThat(page.getContent()).isEmpty();
        verifyNoInteractions(jobPostRepository);
    }

    @Test
    @DisplayName("Tài khoản mới chưa có hành vi tương tác hoặc tìm kiếm -> trả về danh sách rỗng")
    void getRecommendedJobs_newAccountWithoutBehavior_returnsEmpty() {
        when(candidateRepository.findByAccountId(200L)).thenReturn(Optional.of(candidate));
        when(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(100L)).thenReturn(List.of());
        when(interactionRepository.findTop50ByCandidate_IdOrderByCreatedAtDesc(100L)).thenReturn(List.of());
        when(searchHistoryRepository.findTop5ByCandidate_IdOrderBySearchedAtDesc(100L)).thenReturn(List.of());

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(200L, PageRequest.of(0, 10));

        assertThat(page.getContent()).isEmpty();
        verifyNoInteractions(jobPostRepository);
    }

    @Test
    @DisplayName("Hành vi tìm kiếm từ khóa 'Python' -> ưu tiên đề xuất việc làm Python")
    void getRecommendedJobs_searchHistoryMatchesPythonJob() {
        when(candidateRepository.findByAccountId(200L)).thenReturn(Optional.of(candidate));
        when(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(100L)).thenReturn(List.of());
        when(interactionRepository.findTop50ByCandidate_IdOrderByCreatedAtDesc(100L)).thenReturn(List.of());

        CandidateSearchHistory history = CandidateSearchHistory.builder()
                .candidate(candidate)
                .keyword("Python")
                .searchedAt(LocalDateTime.now())
                .build();
        when(searchHistoryRepository.findTop5ByCandidate_IdOrderBySearchedAtDesc(100L)).thenReturn(List.of(history));

        when(jobPostRepository.findOpenJobsForRecommendation(any())).thenReturn(List.of(jobJava, jobPython));
        when(jobAddressRepository.findByJobPost_IdIn(any())).thenReturn(List.of());
        when(jobSkillRepository.findByJobPost_IdIn(any())).thenReturn(List.of());

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(200L, PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getContent().get(0).getId()).isEqualTo(20L);
        assertThat(page.getContent().get(0).getMatchReasons().stream().anyMatch(r -> r.contains("Python"))).isTrue();
    }

    @Test
    @DisplayName("Loại trừ công việc mà ứng viên đã nộp hồ sơ ứng tuyển")
    void getRecommendedJobs_excludesAlreadyAppliedJobs() {
        when(candidateRepository.findByAccountId(200L)).thenReturn(Optional.of(candidate));

        Application app = new Application();
        app.setJobPost(jobJava);
        when(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(100L)).thenReturn(List.of(app));

        CandidateJobInteraction viewPython = CandidateJobInteraction.builder()
                .candidate(candidate)
                .jobPost(jobPython)
                .actionType("VIEW")
                .createdAt(LocalDateTime.now())
                .build();
        when(interactionRepository.findTop50ByCandidate_IdOrderByCreatedAtDesc(100L)).thenReturn(List.of(viewPython));
        when(searchHistoryRepository.findTop5ByCandidate_IdOrderBySearchedAtDesc(100L)).thenReturn(List.of());

        when(jobPostRepository.findOpenJobsForRecommendation(any())).thenReturn(List.of(jobJava, jobPython));
        when(jobAddressRepository.findByJobPost_IdIn(any())).thenReturn(List.of());
        when(jobSkillRepository.findByJobPost_IdIn(any())).thenReturn(List.of());

        Page<RecommendedJobResponse> page = recommendationService.getRecommendedJobs(200L, PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(20L);
    }
}
