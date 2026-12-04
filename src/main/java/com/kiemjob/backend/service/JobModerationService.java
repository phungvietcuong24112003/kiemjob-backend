package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kiemjob.backend.ai.util.AiTextSanitizer;
import com.kiemjob.backend.dto.ai.AiLabelResult;
import com.kiemjob.backend.dto.ai.AiModerationResponse;
import com.kiemjob.backend.dto.moderation.JobModerationResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.JobDetail;
import com.kiemjob.backend.entity.JobModeration;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.JobDetailRepository;
import com.kiemjob.backend.repository.JobModerationRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.RecruiterRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class JobModerationService {

    private static final Logger log = LoggerFactory.getLogger(JobModerationService.class);

    private final JobPostRepository jobPostRepository;
    private final JobDetailRepository jobDetailRepository;
    private final JobModerationRepository jobModerationRepository;
    private final AiModerationService aiModerationService;
    private final ObjectMapper objectMapper;
    private final AccountRepository accountRepository;
    private final RecruiterRepository recruiterRepository;
    private final TransactionTemplate readTxTemplate;
    private final TransactionTemplate writeTxTemplate;

    /**
     * Khóa dùng chung cho mọi thao tác gọi AI Moderation (chấm đơn và chấm hàng loạt).
     * Đảm bảo tuyệt đối không có 2 request AI chạy đồng thời.
     */
    private final ReentrantLock aiExecutionLock = new ReentrantLock();

    @org.springframework.beans.factory.annotation.Value("${moderation.max-checks-per-hour:5}")
    private int maxChecksPerHour = 5;

    public JobModerationService(
            JobPostRepository jobPostRepository,
            JobDetailRepository jobDetailRepository,
            JobModerationRepository jobModerationRepository,
            AiModerationService aiModerationService,
            ObjectMapper objectMapper,
            AccountRepository accountRepository,
            RecruiterRepository recruiterRepository,
            PlatformTransactionManager transactionManager) {
        this.jobPostRepository = jobPostRepository;
        this.jobDetailRepository = jobDetailRepository;
        this.jobModerationRepository = jobModerationRepository;
        this.aiModerationService = aiModerationService;
        this.objectMapper = objectMapper;
        this.accountRepository = accountRepository;
        this.recruiterRepository = recruiterRepository;

        this.readTxTemplate = new TransactionTemplate(transactionManager);
        this.readTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTxTemplate.setReadOnly(true);

        this.writeTxTemplate = new TransactionTemplate(transactionManager);
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public enum BatchItemOutcome {
        SUCCEEDED,
        FAILED,
        SKIPPED
    }

    public record BatchItemResult(
            BatchItemOutcome outcome,
            JobModerationResponse response,
            String errorMessage
    ) {}

    private record JobContentSnapshot(
            String title,
            String description,
            String contentHash,
            boolean eligibleForBatch
    ) {}

    private record AiCallOutcome(
            AiModerationResponse aiResponse,
            String errorMessage
    ) {
        boolean isSuccess() {
            return errorMessage == null;
        }
    }

    /**
     * Chạy kiểm duyệt AI cho bài tuyển dụng với kiểm tra quyền và khóa đồng bộ AI.
     */
    public JobModerationResponse checkJob(Long jobId, String userEmail) {
        boolean locked = false;
        try {
            locked = aiExecutionLock.tryLock(3, TimeUnit.SECONDS);
            if (!locked) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Hệ thống AI đang bận xử lý một yêu cầu khác, vui lòng thử lại sau giây lát."
                );
            }

            // Pha 1: Đọc dữ liệu, kiểm tra quyền và tính contentHash (transaction read-only ngắn)
            JobContentSnapshot snapshot = readTxTemplate.execute(status -> {
                JobPost jobPost = jobPostRepository.findById(jobId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Không tìm thấy bài tuyển dụng ID: " + jobId
                        ));

                Account account = validateAccess(jobPost, userEmail);
                boolean isAdmin = "admin".equalsIgnoreCase(account.getRole());

                if (!isAdmin) {
                    java.time.LocalDateTime oneHourAgo = java.time.LocalDateTime.now().minusHours(1);
                    long recentChecks = jobModerationRepository.countByJobPost_IdAndCreatedAtAfter(jobId, oneHourAgo);
                    if (recentChecks >= maxChecksPerHour) {
                        throw new ResponseStatusException(
                                HttpStatus.TOO_MANY_REQUESTS,
                                "Bài tuyển dụng ID " + jobId + " đã vượt quá giới hạn " + maxChecksPerHour + " lần kiểm duyệt trong 1 giờ. Vui lòng thử lại sau."
                        );
                    }
                }

                return buildSnapshot(jobPost);
            });

            // Pha 2: Gọi AI Service (ngoài DB transaction, bên trong aiExecutionLock)
            AiCallOutcome aiOutcome = executeAiCall(jobId, snapshot.title(), snapshot.description());

            // Pha 3: Kiểm tra contentHash trước khi lưu (transaction ghi ngắn mới)
            return writeTxTemplate.execute(status -> {
                JobPost latestPost = jobPostRepository.findById(jobId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Không tìm thấy bài tuyển dụng ID: " + jobId
                        ));
                JobContentSnapshot latestSnapshot = buildSnapshot(latestPost);
                if (!snapshot.contentHash().equals(latestSnapshot.contentHash())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Nội dung tin tuyển dụng vừa được chỉnh sửa trong lúc AI đang phân tích, vui lòng chấm điểm lại."
                    );
                }

                JobModeration saved = saveModerationResult(latestPost, aiOutcome);
                return JobModerationResponse.fromEntity(saved);
            });
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Yêu cầu chấm điểm AI bị gián đoạn.");
        } finally {
            if (locked) {
                aiExecutionLock.unlock();
            }
        }
    }

    /**
     * Chạy kiểm duyệt AI cho 1 tin trong hàng loạt (Batch).
     * Sử dụng chung aiExecutionLock với checkJob để đảm bảo không có 2 request AI chạy đồng thời.
     * Lỗi AI Service được lưu thành 'error' và trả về FAILED; lỗi DB/hệ thống sẽ ném exception để Batch dừng an toàn.
     */
    public BatchItemResult checkJobForBatch(Long jobId) {
        aiExecutionLock.lock();
        try {
            // Pha 1: Đọc dữ liệu và kiểm tra điều kiện PENDING_REVIEW (transaction read-only ngắn)
            JobContentSnapshot snapshot = readTxTemplate.execute(status -> {
                JobPost jobPost = jobPostRepository.findById(jobId).orElse(null);
                if (jobPost == null || !isEligibleForBatch(jobPost)) {
                    return null;
                }
                return buildSnapshot(jobPost);
            });

            if (snapshot == null) {
                return new BatchItemResult(BatchItemOutcome.SKIPPED, null, "Tin không còn ở trạng thái chờ duyệt");
            }

            // Pha 2: Gọi AI Service (ngoài DB transaction, bên trong aiExecutionLock)
            AiCallOutcome aiOutcome = executeAiCall(jobId, snapshot.title(), snapshot.description());

            // Pha 3: Kiểm tra lại trạng thái và contentHash trước khi lưu (transaction ghi ngắn mới)
            return writeTxTemplate.execute(status -> {
                JobPost latestPost = jobPostRepository.findById(jobId).orElse(null);
                if (latestPost == null || !isEligibleForBatch(latestPost)) {
                    return new BatchItemResult(BatchItemOutcome.SKIPPED, null, "Tin đã được duyệt, từ chối hoặc xóa trong lúc chờ AI");
                }

                JobContentSnapshot latestSnapshot = buildSnapshot(latestPost);
                if (!snapshot.contentHash().equals(latestSnapshot.contentHash())) {
                    log.info("Bỏ qua lưu kết quả AI cho job {} do nội dung đã bị chỉnh sửa trong lúc AI đang phân tích.", jobId);
                    return new BatchItemResult(BatchItemOutcome.SKIPPED, null, "Nội dung tin đã thay đổi trong lúc AI phân tích");
                }

                JobModeration saved = saveModerationResult(latestPost, aiOutcome);
                JobModerationResponse response = JobModerationResponse.fromEntity(saved);
                if ("error".equalsIgnoreCase(saved.getModerationStatus())) {
                    return new BatchItemResult(BatchItemOutcome.FAILED, response, aiOutcome.errorMessage());
                }
                return new BatchItemResult(BatchItemOutcome.SUCCEEDED, response, null);
            });
        } finally {
            aiExecutionLock.unlock();
        }
    }

    private boolean isEligibleForBatch(JobPost jobPost) {
        return "draft".equalsIgnoreCase(jobPost.getStatus())
                && "PENDING_REVIEW".equalsIgnoreCase(jobPost.getModerationStatus());
    }

    private JobContentSnapshot buildSnapshot(JobPost jobPost) {
        List<JobDetail> details = jobDetailRepository.findByJobPost_IdOrderByIdAsc(jobPost.getId());
        StringBuilder description = new StringBuilder();
        if (!details.isEmpty()) {
            for (JobDetail detail : details) {
                description.append("[").append(detail.getTitle()).append("]\n");
                if (detail.getContent() != null) {
                    description.append(AiTextSanitizer.stripHtmlPreservingBreaks(detail.getContent()));
                }
                description.append("\n\n");
            }
        } else {
            description.append(jobPost.getTitle());
            if (jobPost.getEducationalRequirement() != null) {
                description.append("\nYêu cầu học vấn: ").append(jobPost.getEducationalRequirement());
            }
        }

        String title = jobPost.getTitle() != null ? jobPost.getTitle() : "";
        String descStr = description.toString();
        String hash = computeContentHash(title + "\n" + descStr);
        return new JobContentSnapshot(title, descStr, hash, isEligibleForBatch(jobPost));
    }

    private String computeContentHash(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encoded = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(encoded);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Không hỗ trợ thuật toán SHA-256", e);
        }
    }

    private AiCallOutcome executeAiCall(Long jobId, String title, String description) {
        try {
            AiModerationResponse aiResponse = aiModerationService.moderate(title, description);
            return new AiCallOutcome(aiResponse, null);
        } catch (Exception exception) {
            log.error("Lỗi khi kết nối hoặc xử lý kết quả từ AI Moderation Service cho job {}: {}", jobId, exception.getMessage());
            String errorMsg = exception.getMessage() != null
                    ? exception.getMessage()
                    : exception.getClass().getSimpleName();
            return new AiCallOutcome(null, sanitizeErrorMessage(errorMsg));
        }
    }

    private JobModeration saveModerationResult(JobPost jobPost, AiCallOutcome aiOutcome) {
        JobModeration moderation = new JobModeration();
        moderation.setJobPost(jobPost);

        if (aiOutcome.isSuccess()) {
            AiModerationResponse aiResponse = aiOutcome.aiResponse();
            JsonNode result = objectMapper.valueToTree(aiResponse);
            moderation.setResult(result);

            boolean hasRisk = aiResponse != null
                    && aiResponse.results() != null
                    && aiResponse.results().values().stream().anyMatch(this::hasRiskPrediction);

            moderation.setModerationStatus(hasRisk ? "pending_review" : "passed");
        } else {
            ObjectNode errorResult = objectMapper.createObjectNode();
            errorResult.put("error", aiOutcome.errorMessage());
            errorResult.put("status", "FAILED");
            moderation.setResult(errorResult);
            moderation.setModerationStatus("error");
        }

        return jobModerationRepository.save(moderation);
    }

    /**
     * Overload checkJob không truyền email (tự lấy từ SecurityContextHolder nếu có)
     */
    @Transactional
    public JobModerationResponse checkJob(Long jobId) {
        String email = getCurrentAuthEmail();
        return checkJob(jobId, email);
    }

    /**
     * Lấy lịch sử kiểm duyệt của một bài tuyển dụng
     */
    @Transactional(readOnly = true)
    public List<JobModerationResponse> getHistory(Long jobId, String userEmail) {
        JobPost jobPost = jobPostRepository.findById(jobId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Không tìm thấy bài tuyển dụng ID: " + jobId
                ));

        validateAccess(jobPost, userEmail);

        return jobModerationRepository
                .findByJobPost_IdOrderByCreatedAtDescIdDesc(jobId)
                .stream()
                .map(JobModerationResponse::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<JobModerationResponse> getHistory(Long jobId) {
        return getHistory(jobId, getCurrentAuthEmail());
    }

    /**
     * Lấy lần kiểm duyệt gần nhất
     */
    @Transactional(readOnly = true)
    public JobModerationResponse getLatest(Long jobId, String userEmail) {
        JobPost jobPost = jobPostRepository.findById(jobId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Không tìm thấy bài tuyển dụng ID: " + jobId
                ));

        validateAccess(jobPost, userEmail);

        return jobModerationRepository
                .findFirstByJobPost_IdOrderByCreatedAtDescIdDesc(jobId)
                .map(JobModerationResponse::fromEntity)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Bài tuyển dụng chưa được kiểm duyệt"
                ));
    }

    @Transactional(readOnly = true)
    public JobModerationResponse getLatest(Long jobId) {
        return getLatest(jobId, getCurrentAuthEmail());
    }

    /**
     * Kiểm tra quyền:
     * - Admin: Có quyền trên mọi bài tuyển dụng.
     * - Recruiter: Chỉ có quyền trên bài tuyển dụng do chính mình đăng hoặc thuộc công ty của mình.
     * - Khác/Chưa đăng nhập: Ném lỗi 401 hoặc 403.
     */
    private Account validateAccess(JobPost jobPost, String email) {
        if (email == null || email.isBlank() || "anonymousUser".equalsIgnoreCase(email)) {
            // Thử lấy lại từ SecurityContext
            email = getCurrentAuthEmail();
        }

        if (email == null || email.isBlank() || "anonymousUser".equalsIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để thực hiện thao tác");
        }

        Account account = accountRepository.findByEmailIgnoreCase(email.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Tài khoản không tồn tại"));

        if ("admin".equalsIgnoreCase(account.getRole())) {
            return account; // Admin có toàn quyền
        }

        if ("recruiter".equalsIgnoreCase(account.getRole())) {
            Recruiter recruiter = recruiterRepository.findByAccountId(account.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Không tìm thấy hồ sơ nhà tuyển dụng"));

            boolean isOwner = false;
            // So sánh ID người đăng
            if (jobPost.getPostedBy() != null && jobPost.getPostedBy().getId().equals(recruiter.getId())) {
                isOwner = true;
            }
            // So sánh Company ID
            if (!isOwner && jobPost.getCompany() != null && recruiter.getCompanyId() != null
                    && jobPost.getCompany().getId().equals(recruiter.getCompanyId())) {
                isOwner = true;
            }

            if (!isOwner) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Bạn không có quyền quản lý bài tuyển dụng này"
                );
            }
            return account;
        }

        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Chỉ nhà tuyển dụng sở hữu bài đăng hoặc Quản trị viên mới có quyền kiểm duyệt"
        );
    }

    private boolean hasRiskPrediction(AiLabelResult result) {
        return result != null && result.prediction() == 1;
    }

    private String sanitizeErrorMessage(String errorMsg) {
        if (errorMsg == null) {
            return "Lỗi không xác định khi kiểm duyệt AI";
        }
        String sanitized = errorMsg.replaceAll("(?i)bearer\\s+[a-zA-Z0-9_\\-\\.]+", "Bearer [PROTECTED]")
                .replaceAll("(?i)gsk_[a-zA-Z0-9]+", "[PROTECTED_KEY]");
        if (sanitized.length() > 300) {
            sanitized = sanitized.substring(0, 300) + "...";
        }
        return sanitized;
    }

    private String getCurrentAuthEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
            return auth.getName();
        }
        return null;
    }
}
