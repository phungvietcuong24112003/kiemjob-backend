package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.dto.application.ApplicationRequest;
import com.kiemjob.backend.dto.application.ApplicationResponse;
import com.kiemjob.backend.dto.application.ApplicationStatusRequest;
import com.kiemjob.backend.dto.application.BulkApplicationStatusRequest;
import com.kiemjob.backend.dto.application.BulkApplicationStatusResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Application;
import com.kiemjob.backend.entity.ApplicationStatus;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.Cv;
import com.kiemjob.backend.entity.CvJobMatch;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.NotificationType;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.ApplicationRepository;
import com.kiemjob.backend.repository.CvRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.security.AiRateLimiter;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.email.EmailService;
import com.kiemjob.backend.specification.ApplicationSpecification;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class ApplicationService {

    public static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ApplicationRepository applicationRepository;
    private final JobPostRepository jobPostRepository;
    private final CvRepository cvRepository;
    private final AccountRepository accountRepository;
    private final CurrentUserService currentUserService;
    private final CvOwnershipService cvOwnershipService;
    private final EmailService emailService;
    private final CvAnalysisService cvAnalysisService;
    private final AiRateLimiter aiRateLimiter;
    private final Clock clock;

    @Autowired(required = false)
    private CandidateInteractionService candidateInteractionService;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private CvJobMatchService cvJobMatchService;

    public void setCandidateInteractionService(CandidateInteractionService candidateInteractionService) {
        this.candidateInteractionService = candidateInteractionService;
    }

    public void setNotificationService(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    public void setCvJobMatchService(CvJobMatchService cvJobMatchService) {
        this.cvJobMatchService = cvJobMatchService;
    }

    @Autowired

    public ApplicationService(
            ApplicationRepository applicationRepository,
            JobPostRepository jobPostRepository,
            CvRepository cvRepository,
            AccountRepository accountRepository,
            CurrentUserService currentUserService,
            CvOwnershipService cvOwnershipService,
            EmailService emailService,
            CvAnalysisService cvAnalysisService,
            AiRateLimiter aiRateLimiter,
            Clock clock
    ) {
        this.applicationRepository = applicationRepository;
        this.jobPostRepository = jobPostRepository;
        this.cvRepository = cvRepository;
        this.accountRepository = accountRepository;
        this.currentUserService = currentUserService;
        this.cvOwnershipService = cvOwnershipService;
        this.emailService = emailService;
        this.cvAnalysisService = cvAnalysisService;
        this.aiRateLimiter = aiRateLimiter;
        this.clock = clock != null ? clock : Clock.system(VIETNAM_ZONE);
    }

    public ApplicationService(
            ApplicationRepository applicationRepository,
            JobPostRepository jobPostRepository,
            CvRepository cvRepository,
            AccountRepository accountRepository,
            CurrentUserService currentUserService,
            CvOwnershipService cvOwnershipService,
            EmailService emailService,
            CvAnalysisService cvAnalysisService,
            AiRateLimiter aiRateLimiter
    ) {
        this(applicationRepository, jobPostRepository, cvRepository, accountRepository,
                currentUserService, cvOwnershipService, emailService, cvAnalysisService,
                aiRateLimiter, Clock.system(VIETNAM_ZONE));
    }

    public ApplicationResponse apply(
            Long jobPostId,
            ApplicationRequest request) {

        Candidate candidate = currentUserService.requireCandidate();

        // Kiểm tra CV thuộc về ứng viên đang đăng nhập
        cvOwnershipService.checkOwnership(request.getCvId(), candidate.getAccountId());

        JobPost jobPost = jobPostRepository.findById(jobPostId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng"));

        String status = jobPost.getStatus();
        if (!"open".equalsIgnoreCase(status)) {
            if (status == null || "draft".equalsIgnoreCase(status)) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng chưa được mở ứng tuyển");
            } else if ("closed".equalsIgnoreCase(status)) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng đã đóng, không còn nhận hồ sơ");
            } else if ("expired".equalsIgnoreCase(status)) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng đã hết hạn nộp hồ sơ");
            } else {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng không ở trạng thái nhận hồ sơ");
            }
        }

        if (jobPost.getApplicationDeadline() != null) {
            LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
            if (today.isAfter(jobPost.getApplicationDeadline())) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng đã hết hạn nộp hồ sơ");
            }
        }

        if (applicationRepository.existsByJobPost_IdAndCv_Id(jobPostId, request.getCvId())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT, "Bạn đã nộp CV này cho tin tuyển dụng");
        }

        Application application = new Application();
        application.setJobPost(jobPost);
        application.setCv(cvRepository.getReferenceById(request.getCvId()));
        application.setCoverLatter(normalize(request.getCoverLatter()));
        application.setStatus(ApplicationStatus.PENDING.getValue());

        try {
            Application saved = applicationRepository.saveAndFlush(application);
            if (candidateInteractionService != null) {
                try {
                    candidateInteractionService.recordApply(candidate.getId(), jobPost.getId());
                } catch (Exception ex) {
                    log.warn("Không thể ghi nhận tương tác APPLY: {}", ex.getMessage());
                }
            }
            if (notificationService != null && jobPost.getPostedBy() != null && jobPost.getPostedBy().getAccountId() != null) {
                try {
                    notificationService.createNotification(
                            jobPost.getPostedBy().getAccountId(),
                            "Có ứng viên mới ứng tuyển",
                            "Ứng viên " + (candidate.getFullname() != null ? candidate.getFullname() : "mới") + " vừa nộp hồ sơ vào vị trí \"" + jobPost.getTitle() + "\"",
                            NotificationType.APPLICATION,
                            saved.getId()
                    );
                } catch (Exception ex) {
                    log.warn("Không thể tạo thông báo APPLY cho recruiter: {}", ex.getMessage());
                }
            }
            return toSingleResponse(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "CV này đã ứng tuyển vào tin tuyển dụng");
        }
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsForCurrentUser(Long cvId, Long candidateId) {
        if (currentUserService.isAdmin()) {
            if (cvId != null) {
                return toResponseList(applicationRepository.findByCv_IdOrderByAppliedAtDesc(cvId));
            }
            if (candidateId != null) {
                return toResponseList(applicationRepository.findByCv_Candidate_IdOrderByAppliedAtDesc(candidateId));
            }
            return toResponseList(applicationRepository.findAll());
        }

        Candidate candidate = currentUserService.requireCandidate();
        if (cvId != null) {
            cvOwnershipService.checkOwnership(cvId, candidate.getAccountId());
            return toResponseList(applicationRepository.findByCv_IdOrderByAppliedAtDesc(cvId));
        }

        return toResponseList(applicationRepository.findByCv_Candidate_AccountIdOrderByAppliedAtDesc(candidate.getAccountId()));
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> getByJobPost(Long jobPostId) {
        JobPost jobPost = jobPostRepository.findById(jobPostId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng"));

        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (jobPost.getCompany() == null || recruiter.getCompanyId() == null
                    || !jobPost.getCompany().getId().equals(recruiter.getCompanyId())) {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Bạn không có quyền xem danh sách ứng tuyển của tin này");
            }
        }

        return toResponseList(applicationRepository.findByJobPost_IdOrderByAppliedAtDesc(jobPostId));
    }

    @Transactional(readOnly = true)
    public Page<ApplicationResponse> getByJobPostPaged(
            Long jobPostId,
            String status,
            String keyword,
            Pageable pageable
    ) {
        JobPost jobPost = jobPostRepository.findById(jobPostId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng"));

        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (jobPost.getCompany() == null || recruiter.getCompanyId() == null
                    || !jobPost.getCompany().getId().equals(recruiter.getCompanyId())) {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Bạn không có quyền xem danh sách ứng tuyển của tin này");
            }
        }

        Specification<Application> spec = ApplicationSpecification.filterApplications(
                jobPostId,
                null,
                status,
                keyword
        );

        return toResponsePage(applicationRepository.findAll(spec, pageable));
    }

    @Transactional(readOnly = true)
    public Page<ApplicationResponse> getApplicationsForRecruiter(
            Long jobId,
            String status,
            String keyword,
            Pageable pageable
    ) {
        Long companyId = null;
        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            companyId = recruiter.getCompanyId();
            if (companyId == null) {
                return Page.empty(pageable);
            }
        }

        Specification<Application> spec = ApplicationSpecification.filterApplications(
                jobId,
                companyId,
                status,
                keyword
        );

        return toResponsePage(applicationRepository.findAll(spec, pageable));
    }

    public ApplicationResponse getById(Long id) {
        Application application = applicationRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển"));

        if (currentUserService.isAdmin()) {
            return toSingleResponse(application);
        }

        Account account = currentUserService.requireAccount();

        // Ứng viên chủ đơn
        if ("candidate".equalsIgnoreCase(account.getRole())) {
            if (application.getCv() != null && application.getCv().getCandidate() != null
                    && account.getId().equals(application.getCv().getCandidate().getAccountId())) {
                return toSingleResponse(application);
            }
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển");
        }

        // Nhà tuyển dụng sở hữu bài
        if ("recruiter".equalsIgnoreCase(account.getRole())) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (application.getJobPost() != null && application.getJobPost().getCompany() != null
                    && recruiter.getCompanyId() != null
                    && recruiter.getCompanyId().equals(application.getJobPost().getCompany().getId())) {

                // Mở CV lần đầu: tự động chuyển pending -> viewed ở backend
                if (ApplicationStatus.PENDING.getValue().equalsIgnoreCase(application.getStatus())) {
                    application.setStatus(ApplicationStatus.VIEWED.getValue());
                    application = applicationRepository.save(application);
                    sendNotificationEmail(application, ApplicationStatus.VIEWED.getValue());
                }

                return toSingleResponse(application);
            }
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển");
        }

        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền truy cập hồ sơ này");
    }

    public ApplicationResponse updateStatus(
            Long id,
            ApplicationStatusRequest request) {

        Application application = applicationRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển"));

        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (application.getJobPost() == null || application.getJobPost().getCompany() == null
                    || recruiter.getCompanyId() == null
                    || !recruiter.getCompanyId().equals(application.getJobPost().getCompany().getId())) {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Bạn không có quyền cập nhật trạng thái đơn ứng tuyển này");
            }
        }

        ApplicationStatus currentStatus = ApplicationStatus.fromValue(application.getStatus());
        ApplicationStatus targetStatus = ApplicationStatus.fromValue(request.getStatus());

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Không thể chuyển trạng thái từ '" + currentStatus.getLabel() + "' sang '" + targetStatus.getLabel() + "'. Vui lòng thao tác theo đúng quy trình tuyển dụng.");
        }

        String oldStatus = application.getStatus();
        application.setStatus(targetStatus.getValue());

        Application saved = applicationRepository.save(application);

        // Gửi email thông báo cho ứng viên khi trạng thái đơn ứng tuyển thay đổi
        if (!targetStatus.getValue().equalsIgnoreCase(oldStatus)) {
            sendNotificationEmail(saved, targetStatus.getValue());
            if (notificationService != null && saved.getCv() != null && saved.getCv().getCandidate() != null
                    && saved.getCv().getCandidate().getAccountId() != null) {
                try {
                    String jobTitle = saved.getJobPost() != null ? saved.getJobPost().getTitle() : "tin tuyển dụng";
                    notificationService.createNotification(
                            saved.getCv().getCandidate().getAccountId(),
                            "Cập nhật trạng thái ứng tuyển",
                            "Hồ sơ ứng tuyển vị trí \"" + jobTitle + "\" của bạn đã được chuyển sang: " + targetStatus.getLabel(),
                            NotificationType.APPLICATION,
                            saved.getId()
                    );
                } catch (Exception ex) {
                    log.warn("Không thể tạo thông báo cập nhật trạng thái ứng tuyển cho ứng viên: {}", ex.getMessage());
                }
            }
        }

        return toSingleResponse(saved);
    }

    public BulkApplicationStatusResponse bulkUpdateStatus(BulkApplicationStatusRequest request) {
        if (!currentUserService.isAdmin() && !currentUserService.isRecruiter()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền cập nhật trạng thái đơn ứng tuyển");
        }

        Recruiter recruiter = currentUserService.isAdmin() ? null : currentUserService.requireRecruiter();
        Long companyId = recruiter != null ? recruiter.getCompanyId() : null;

        ApplicationStatus targetStatus = ApplicationStatus.fromValue(request.getStatus());
        List<Application> apps = applicationRepository.findByIdIn(request.getIds());

        List<Long> updatedIds = new ArrayList<>();
        for (Application app : apps) {
            // Kiểm tra quyền sở hữu đối với từng đơn
            if (recruiter != null) {
                if (app.getJobPost() == null || app.getJobPost().getCompany() == null
                        || companyId == null || !companyId.equals(app.getJobPost().getCompany().getId())) {
                    continue; // Bỏ qua đơn không thuộc công ty mình
                }
            }

            ApplicationStatus currentStatus;
            try {
                currentStatus = ApplicationStatus.fromValue(app.getStatus());
            } catch (Exception ex) {
                currentStatus = ApplicationStatus.PENDING;
            }

            if (currentStatus.canTransitionTo(targetStatus)) {
                String oldStatus = app.getStatus();
                app.setStatus(targetStatus.getValue());
                applicationRepository.save(app);
                updatedIds.add(app.getId());

                if (!targetStatus.getValue().equalsIgnoreCase(oldStatus)) {
                    sendNotificationEmail(app, targetStatus.getValue());
                }
            }
        }

        return BulkApplicationStatusResponse.builder()
                .updatedCount(updatedIds.size())
                .updatedIds(updatedIds)
                .status(targetStatus.getValue())
                .message("Đã cập nhật thành công " + updatedIds.size() + "/" + request.getIds().size() + " đơn ứng tuyển sang '" + targetStatus.getLabel() + "'")
                .build();
    }

    public ApplicationAiScoreResponse scoreApplicationAgainstJob(Long id) {
        return scoreApplicationAgainstJob(id, false);
    }

    public ApplicationAiScoreResponse scoreApplicationAgainstJob(Long id, boolean forceRefresh) {
        Application application = applicationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển"));

        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (application.getJobPost() == null || application.getJobPost().getCompany() == null
                    || recruiter.getCompanyId() == null
                    || !recruiter.getCompanyId().equals(application.getJobPost().getCompany().getId())) {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Bạn không có quyền yêu cầu chấm điểm cho hồ sơ này");
            }
        }

        if (cvJobMatchService != null) {
            return cvJobMatchService.matchApplication(id, forceRefresh);
        }

        // Fallback về CvAnalysisService nếu chưa bật CvJobMatchService
        return cvAnalysisService.scoreApplicationAgainstJob(id);
    }

    @Transactional(readOnly = true)
    public ApplicationAiScoreResponse getSavedAiScore(Long id) {
        if (cvJobMatchService == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Chưa có dữ liệu phân tích CV-Job");
        }
        return cvJobMatchService.getSavedMatchForApplication(id);
    }

    private void sendNotificationEmail(Application application, String newStatus) {
        try {
            if (application.getCv() == null || application.getCv().getCandidate() == null) {
                return;
            }
            Long accountId = application.getCv().getCandidate().getAccountId();
            if (accountId == null) {
                return;
            }
            accountRepository.findById(accountId).ifPresent(account -> {
                String email = account.getEmail();
                if (email != null && !email.isBlank()) {
                    String candidateName = application.getCv().getCandidate().getFullname();
                    String jobTitle = (application.getJobPost() != null && application.getJobPost().getTitle() != null)
                            ? application.getJobPost().getTitle()
                            : "Vị trí tuyển dụng";
                    String companyName = (application.getJobPost() != null && application.getJobPost().getCompany() != null
                            && application.getJobPost().getCompany().getName() != null)
                            ? application.getJobPost().getCompany().getName()
                            : "Doanh nghiệp tuyển dụng";

                    emailService.sendApplicationStatusUpdate(
                            email,
                            candidateName,
                            jobTitle,
                            companyName,
                            newStatus
                    );
                    log.info("Sent application status update email to {} for application #{}", email, application.getId());
                }
            });
        } catch (Exception ex) {
            log.error("Không thể gửi email thông báo trạng thái cho đơn #{}: {}", application.getId(), ex.getMessage());
        }
    }

    public void withdraw(Long id) {
        Application application = applicationRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển"));

        Candidate candidate = currentUserService.requireCandidate();

        if (application.getCv() == null || application.getCv().getCandidate() == null
                || !candidate.getId().equals(application.getCv().getCandidate().getId())) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "Bạn không có quyền rút đơn ứng tuyển này");
        }

        if (!ApplicationStatus.PENDING.getValue().equalsIgnoreCase(application.getStatus())) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Chỉ có thể rút đơn khi đang ở trạng thái chờ xử lý (pending)");
        }

        applicationRepository.delete(application);
    }

    private Map<Long, String> fetchCandidateEmails(Collection<Application> applications) {
        if (applications == null || applications.isEmpty()) {
            return Collections.emptyMap();
        }

        Set<Long> accountIds = applications.stream()
                .filter(Objects::nonNull)
                .map(Application::getCv)
                .filter(Objects::nonNull)
                .map(Cv::getCandidate)
                .filter(Objects::nonNull)
                .map(Candidate::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (accountIds.isEmpty()) {
            return Collections.emptyMap();
        }

        return accountRepository.findAllById(accountIds).stream()
                .filter(Objects::nonNull)
                .filter(a -> a.getId() != null && a.getEmail() != null)
                .collect(Collectors.toMap(Account::getId, Account::getEmail, (existing, replacement) -> existing));
    }

    private ApplicationResponse toResponse(
            Application application,
            Map<Long, String> emailByAccountId,
            Map<Long, CvJobMatch> matchesByAppId
    ) {
        if (application == null) {
            return null;
        }
        String email = null;
        if (application.getCv() != null && application.getCv().getCandidate() != null) {
            Long accountId = application.getCv().getCandidate().getAccountId();
            if (accountId != null && emailByAccountId != null) {
                email = emailByAccountId.get(accountId);
            }
        }
        ApplicationResponse res = ApplicationResponse.fromEntity(application, email);
        if (res != null && matchesByAppId != null && application.getId() != null) {
            CvJobMatch match = matchesByAppId.get(application.getId());
            if (match != null) {
                res.setAiScoreStatus(match.getStatus());
                res.setAiOverallScore(match.getOverallScore() != null ? match.getOverallScore().intValue() : null);
            }
        }
        return res;
    }

    private Map<Long, CvJobMatch> fetchMatches(Collection<Application> applications) {
        if (cvJobMatchService == null || applications == null || applications.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> appIds = applications.stream()
                .filter(Objects::nonNull)
                .map(Application::getId)
                .filter(Objects::nonNull)
                .toList();
        return cvJobMatchService.getMatchesByApplicationIds(appIds);
    }

    private List<ApplicationResponse> toResponseList(List<Application> applications) {
        if (applications == null || applications.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> emails = fetchCandidateEmails(applications);
        Map<Long, CvJobMatch> matches = fetchMatches(applications);
        return applications.stream()
                .map(app -> toResponse(app, emails, matches))
                .toList();
    }

    private Page<ApplicationResponse> toResponsePage(Page<Application> page) {
        if (page == null || page.isEmpty()) {
            return Page.empty(page != null ? page.getPageable() : Pageable.unpaged());
        }
        Map<Long, String> emails = fetchCandidateEmails(page.getContent());
        Map<Long, CvJobMatch> matches = fetchMatches(page.getContent());
        return page.map(app -> toResponse(app, emails, matches));
    }

    private ApplicationResponse toSingleResponse(Application application) {
        if (application == null) {
            return null;
        }
        String email = null;
        if (application.getCv() != null && application.getCv().getCandidate() != null) {
            Long accountId = application.getCv().getCandidate().getAccountId();
            if (accountId != null) {
                email = accountRepository.findById(accountId)
                        .map(Account::getEmail)
                        .orElse(null);
            }
        }
        return ApplicationResponse.fromEntity(application, email);
    }

    private String normalize(String str) {
        if (str == null) return null;
        String trimmed = str.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
