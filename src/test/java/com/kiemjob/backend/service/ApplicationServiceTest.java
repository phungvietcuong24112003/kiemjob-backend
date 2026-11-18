package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.application.ApplicationRequest;
import com.kiemjob.backend.dto.application.ApplicationResponse;
import com.kiemjob.backend.dto.application.ApplicationStatusRequest;
import com.kiemjob.backend.dto.application.BulkApplicationStatusRequest;
import com.kiemjob.backend.dto.application.BulkApplicationStatusResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.ApplicationRepository;
import com.kiemjob.backend.repository.CvRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.security.AiRateLimiter;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.email.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApplicationServiceTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final LocalDate today = LocalDate.of(2026, 11, 15);

    @Mock
    private ApplicationRepository applicationRepository;
    @Mock
    private JobPostRepository jobPostRepository;
    @Mock
    private CvRepository cvRepository;
    @Mock
    private AccountRepository accountRepository;
    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private CvOwnershipService cvOwnershipService;
    @Mock
    private EmailService emailService;
    @Mock
    private CvAnalysisService cvAnalysisService;
    @Mock
    private AiRateLimiter aiRateLimiter;

    private ApplicationService applicationService;

    private Recruiter recruiter;
    private Company company;
    private JobPost jobPost;
    private Candidate candidate;
    private Cv cv;
    private Application application;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(today.atStartOfDay(VIETNAM_ZONE).toInstant(), VIETNAM_ZONE);

        applicationService = new ApplicationService(
                applicationRepository,
                jobPostRepository,
                cvRepository,
                accountRepository,
                currentUserService,
                cvOwnershipService,
                emailService,
                cvAnalysisService,
                aiRateLimiter,
                fixedClock
        );

        company = new Company();
        ReflectionTestUtils.setField(company, "id", 100L);

        recruiter = new Recruiter();
        ReflectionTestUtils.setField(recruiter, "id", 10L);
        recruiter.setCompanyId(100L);

        jobPost = new JobPost();
        jobPost.setId(50L);
        jobPost.setTitle("Lập trình viên Java");
        jobPost.setCompany(company);

        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 20L);
        candidate.setAccountId(200L);
        candidate.setFullname("Nguyen Van A");

        cv = new Cv();
        ReflectionTestUtils.setField(cv, "id", 30L);
        cv.setCandidate(candidate);

        application = new Application();
        application.setId(1L);
        application.setJobPost(jobPost);
        application.setCv(cv);
        application.setStatus("pending");
    }

    // ==========================================
    // CÁC TEST CHO PHƯƠNG THỨC apply()
    // ==========================================

    @Test
    @DisplayName("Nộp thành công khi tin tuyển dụng có status = open và deadline là null")
    void apply_success_openStatus_nullDeadline() {
        jobPost.setStatus("open");
        jobPost.setApplicationDeadline(null);

        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(applicationRepository.existsByJobPost_IdAndCv_Id(50L, 30L)).thenReturn(false);
        when(cvRepository.getReferenceById(30L)).thenReturn(cv);
        when(applicationRepository.saveAndFlush(any(Application.class))).thenAnswer(inv -> {
            Application a = inv.getArgument(0);
            a.setId(99L);
            return a;
        });

        Account acc = new Account();
        acc.setEmail("candidate@test.com");
        when(accountRepository.findById(200L)).thenReturn(Optional.of(acc));

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);
        req.setCoverLatter("Thư ứng tuyển");

        ApplicationResponse resp = applicationService.apply(50L, req);

        assertThat(resp).isNotNull();
        assertThat(resp.getStatus()).isEqualTo("pending");
        assertThat(resp.getJobPostId()).isEqualTo(50L);
        assertThat(resp.getCvId()).isEqualTo(30L);
        assertThat(resp.getCandidateEmail()).isEqualTo("candidate@test.com");
        verify(cvOwnershipService).checkOwnership(30L, 200L);
        verify(applicationRepository).saveAndFlush(any(Application.class));
    }

    @Test
    @DisplayName("Nộp thất bại khi tin tuyển dụng có status = draft")
    void apply_throwsBadRequest_whenStatusDraft() {
        jobPost.setStatus("draft");

        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Tin tuyển dụng chưa được mở ứng tuyển");

        verify(applicationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Nộp thất bại khi tin tuyển dụng có status = closed hoặc expired")
    void apply_throwsBadRequest_whenStatusClosedOrExpired() {
        jobPost.setStatus("closed");
        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Tin tuyển dụng đã đóng, không còn nhận hồ sơ");

        jobPost.setStatus("expired");
        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Tin tuyển dụng đã hết hạn nộp hồ sơ");

        verify(applicationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Nộp thất bại khi hạn nộp đã qua vào ngày hôm qua")
    void apply_throwsBadRequest_whenDeadlinePassedYesterday() {
        jobPost.setStatus("open");
        jobPost.setApplicationDeadline(today.minusDays(1)); // 2026-11-14

        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Tin tuyển dụng đã hết hạn nộp hồ sơ");

        verify(applicationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Nộp thành công khi hạn nộp chính là ngày hôm nay")
    void apply_success_whenDeadlineIsToday() {
        jobPost.setStatus("open");
        jobPost.setApplicationDeadline(today); // 2026-11-15: hôm nay

        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(applicationRepository.existsByJobPost_IdAndCv_Id(50L, 30L)).thenReturn(false);
        when(cvRepository.getReferenceById(30L)).thenReturn(cv);
        when(applicationRepository.saveAndFlush(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        ApplicationResponse resp = applicationService.apply(50L, req);

        assertThat(resp).isNotNull();
        assertThat(resp.getStatus()).isEqualTo("pending");
        verify(applicationRepository).saveAndFlush(any(Application.class));
    }

    @Test
    @DisplayName("Nộp thất bại (409 Conflict) khi CV đã từng nộp cho tin tuyển dụng")
    void apply_throwsConflict_whenDuplicateCv() {
        jobPost.setStatus("open");
        jobPost.setApplicationDeadline(today.plusDays(5));

        when(currentUserService.requireCandidate()).thenReturn(candidate);
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(applicationRepository.existsByJobPost_IdAndCv_Id(50L, 30L)).thenReturn(true);

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Bạn đã nộp CV này cho tin tuyển dụng");

        verify(applicationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Nộp thất bại khi CV không thuộc sở hữu của candidate")
    void apply_throwsForbidden_whenCvNotOwnedByCandidate() {
        when(currentUserService.requireCandidate()).thenReturn(candidate);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền sử dụng CV này"))
                .when(cvOwnershipService).checkOwnership(30L, 200L);

        ApplicationRequest req = new ApplicationRequest();
        req.setCvId(30L);

        assertThatThrownBy(() -> applicationService.apply(50L, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Bạn không có quyền sử dụng CV này");

        verify(jobPostRepository, never()).findById(any());
    }

    // ==========================================
    // TEST TRIỆT TIÊU N+1 QUERY
    // ==========================================

    @Test
    @DisplayName("Triệt tiêu N+1 query: chỉ gọi findAllById đúng 1 lần khi map danh sách đơn ứng tuyển")
    void getApplications_noNPlusOneQuery() {
        Candidate cand1 = new Candidate();
        ReflectionTestUtils.setField(cand1, "id", 101L);
        cand1.setAccountId(201L);

        Candidate cand2 = new Candidate();
        ReflectionTestUtils.setField(cand2, "id", 102L);
        cand2.setAccountId(202L);

        Cv cv1 = new Cv();
        ReflectionTestUtils.setField(cv1, "id", 301L);
        cv1.setCandidate(cand1);

        Cv cv2 = new Cv();
        ReflectionTestUtils.setField(cv2, "id", 302L);
        cv2.setCandidate(cand2);

        Application app1 = new Application();
        app1.setId(11L);
        app1.setCv(cv1);

        Application app2 = new Application();
        app2.setId(12L);
        app2.setCv(cv2);

        when(currentUserService.isAdmin()).thenReturn(true);
        when(applicationRepository.findAll()).thenReturn(List.of(app1, app2));

        Account acc1 = new Account();
        ReflectionTestUtils.setField(acc1, "id", 201L);
        acc1.setEmail("cand1@test.com");

        Account acc2 = new Account();
        ReflectionTestUtils.setField(acc2, "id", 202L);
        acc2.setEmail("cand2@test.com");

        when(accountRepository.findAllById(anySet())).thenReturn(List.of(acc1, acc2));

        List<ApplicationResponse> responses = applicationService.getApplicationsForCurrentUser(null, null);

        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).getCandidateEmail()).isEqualTo("cand1@test.com");
        assertThat(responses.get(1).getCandidateEmail()).isEqualTo("cand2@test.com");

        // Đảm bảo findAllById chỉ được gọi đúng 1 lần cho cả danh sách
        verify(accountRepository, times(1)).findAllById(anySet());
        // Đảm bảo tuyệt đối không gọi N+1 câu findById
        verify(accountRepository, never()).findById(any());
    }

    // ==========================================
    // CÁC TEST HIỆN CÓ
    // ==========================================

    @Test
    @DisplayName("Cập nhật trạng thái hợp lệ: pending -> viewed")
    void updateStatus_validTransition_success() {
        Account candidateAccount = new Account();
        candidateAccount.setEmail("candidate@test.com");
        when(accountRepository.findById(200L)).thenReturn(Optional.of(candidateAccount));

        when(applicationRepository.findById(1L)).thenReturn(Optional.of(application));
        when(currentUserService.isAdmin()).thenReturn(false);
        when(currentUserService.requireRecruiter()).thenReturn(recruiter);
        when(applicationRepository.save(any(Application.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ApplicationStatusRequest request = new ApplicationStatusRequest();
        request.setStatus("viewed");

        ApplicationResponse response = applicationService.updateStatus(1L, request);

        assertThat(response.getStatus()).isEqualTo("viewed");
        verify(emailService).sendApplicationStatusUpdate(eq("candidate@test.com"), any(), any(), any(), eq("viewed"));
    }

    @Test
    @DisplayName("Cập nhật trạng thái không hợp lệ: pending -> interview ném 400 với message tiếng Việt")
    void updateStatus_invalidTransition_throwsBadRequest() {
        when(applicationRepository.findById(1L)).thenReturn(Optional.of(application));
        when(currentUserService.isAdmin()).thenReturn(false);
        when(currentUserService.requireRecruiter()).thenReturn(recruiter);

        ApplicationStatusRequest request = new ApplicationStatusRequest();
        request.setStatus("interview");

        assertThatThrownBy(() -> applicationService.updateStatus(1L, request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Không thể chuyển trạng thái");
    }

    @Test
    @DisplayName("Recruiter công ty khác không có quyền cập nhật trạng thái đơn (403)")
    void updateStatus_otherRecruiter_throwsForbidden() {
        Company otherCompany = new Company();
        ReflectionTestUtils.setField(otherCompany, "id", 999L);
        Recruiter otherRecruiter = new Recruiter();
        ReflectionTestUtils.setField(otherRecruiter, "id", 99L);
        otherRecruiter.setCompanyId(999L);

        when(applicationRepository.findById(1L)).thenReturn(Optional.of(application));
        when(currentUserService.isAdmin()).thenReturn(false);
        when(currentUserService.requireRecruiter()).thenReturn(otherRecruiter);

        ApplicationStatusRequest request = new ApplicationStatusRequest();
        request.setStatus("viewed");

        assertThatThrownBy(() -> applicationService.updateStatus(1L, request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Bạn không có quyền");
    }

    @Test
    @DisplayName("Cập nhật trạng thái hàng loạt (bulkUpdateStatus)")
    void bulkUpdateStatus_success() {
        Application app2 = new Application();
        app2.setId(2L);
        app2.setJobPost(jobPost);
        app2.setStatus("pending");

        when(currentUserService.isAdmin()).thenReturn(false);
        when(currentUserService.isRecruiter()).thenReturn(true);
        when(currentUserService.requireRecruiter()).thenReturn(recruiter);
        when(applicationRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(application, app2));
        when(applicationRepository.save(any(Application.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BulkApplicationStatusRequest request = new BulkApplicationStatusRequest();
        request.setIds(List.of(1L, 2L));
        request.setStatus("viewed");

        BulkApplicationStatusResponse response = applicationService.bulkUpdateStatus(request);

        assertThat(response.getUpdatedCount()).isEqualTo(2);
        assertThat(response.getUpdatedIds()).containsExactly(1L, 2L);
        assertThat(response.getStatus()).isEqualTo("viewed");
    }

    @Test
    @DisplayName("Mở CV lần đầu: tự động chuyển pending sang viewed ở backend")
    void getById_recruiterOpenPendingApplication_autoTransitionsToViewed() {
        Account recruiterAccount = new Account();
        recruiterAccount.setRole("recruiter");

        when(applicationRepository.findById(1L)).thenReturn(Optional.of(application));
        when(currentUserService.isAdmin()).thenReturn(false);
        when(currentUserService.requireAccount()).thenReturn(recruiterAccount);
        when(currentUserService.requireRecruiter()).thenReturn(recruiter);
        when(applicationRepository.save(any(Application.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ApplicationResponse response = applicationService.getById(1L);

        assertThat(response.getStatus()).isEqualTo("viewed");
        assertThat(application.getStatus()).isEqualTo("viewed");
    }
}
