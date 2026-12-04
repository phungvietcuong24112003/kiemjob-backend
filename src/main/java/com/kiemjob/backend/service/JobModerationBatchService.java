package com.kiemjob.backend.service;

import com.kiemjob.backend.config.ai.AiModerationProperties;
import com.kiemjob.backend.dto.moderation.BatchModerationStatusResponse;
import com.kiemjob.backend.dto.moderation.BatchModerationStatusResponse.BatchErrorItem;
import com.kiemjob.backend.repository.JobPostRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quản lý hàng đợi chấm điểm AI hàng loạt (in-memory, xử lý tuần tự 1 tin/lần).
 * Không lưu trạng thái hàng đợi vào PostgreSQL; khi Backend restart sẽ reset về IDLE.
 */
@Service
public class JobModerationBatchService {

    private static final Logger log = LoggerFactory.getLogger(JobModerationBatchService.class);
    private static final int MAX_RECENT_ERRORS = 20;

    public enum BatchStatus {
        IDLE,
        RUNNING,
        STOPPING,
        STOPPED,
        COMPLETED
    }

    private final JobPostRepository jobPostRepository;
    private final JobModerationService jobModerationService;
    private final AiModerationProperties properties;

    private final ExecutorService batchExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ai-moderation-batch-worker");
        t.setDaemon(true);
        return t;
    });

    private final Object stateLock = new Object();
    private final Object sleepMonitor = new Object();
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    private BatchStatus status = BatchStatus.IDLE;
    private int total = 0;
    private int succeeded = 0;
    private int failed = 0;
    private int skipped = 0;
    private Long currentJobId = null;
    private LocalDateTime startedAt = null;
    private LocalDateTime finishedAt = null;
    private String startedByEmail = null;
    private String stopReason = null;
    private final Deque<BatchErrorItem> recentErrors = new ArrayDeque<>();

    public JobModerationBatchService(
            JobPostRepository jobPostRepository,
            JobModerationService jobModerationService,
            AiModerationProperties properties) {
        this.jobPostRepository = jobPostRepository;
        this.jobModerationService = jobModerationService;
        this.properties = properties;
    }

    /**
     * Khởi chạy phiên chấm điểm AI hàng loạt cho các tin PENDING_REVIEW chưa có kết quả AI hoặc bị error.
     */
    public BatchModerationStatusResponse startBatch(String adminEmail) {
        List<Long> pendingJobIds;
        synchronized (stateLock) {
            if (status == BatchStatus.RUNNING || status == BatchStatus.STOPPING) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Đang có một tiến trình chấm điểm AI hàng loạt hoạt động. Vui lòng theo dõi hoặc dừng trước khi chạy mới."
                );
            }

            pendingJobIds = jobPostRepository.findPendingJobIdsForAiModeration();

            this.total = pendingJobIds.size();
            this.succeeded = 0;
            this.failed = 0;
            this.skipped = 0;
            this.currentJobId = null;
            this.startedAt = LocalDateTime.now();
            this.finishedAt = null;
            this.startedByEmail = adminEmail;
            this.stopReason = null;
            this.recentErrors.clear();
            this.stopRequested.set(false);

            if (pendingJobIds.isEmpty()) {
                this.status = BatchStatus.COMPLETED;
                this.finishedAt = LocalDateTime.now();
                return buildSnapshotLocked();
            }

            this.status = BatchStatus.RUNNING;
            batchExecutor.submit(() -> runBatchLoop(pendingJobIds));
            return buildSnapshotLocked();
        }
    }

    /**
     * Yêu cầu dừng an toàn hàng đợi (chờ request AI hiện tại hoàn thành nếu đang chạy).
     */
    public BatchModerationStatusResponse stopBatch() {
        synchronized (stateLock) {
            if (status == BatchStatus.RUNNING) {
                stopRequested.set(true);
                status = BatchStatus.STOPPING;
                stopReason = "Quản trị viên yêu cầu dừng";
                synchronized (sleepMonitor) {
                    sleepMonitor.notifyAll();
                }
            }
            return buildSnapshotLocked();
        }
    }

    /**
     * Lấy trạng thái tiến độ hiện tại.
     */
    public BatchModerationStatusResponse getStatus() {
        synchronized (stateLock) {
            return buildSnapshotLocked();
        }
    }

    private void runBatchLoop(List<Long> jobIds) {
        long delayMs = Math.max(0L, properties.getBatchDelayMs());
        boolean stoppedByFatalError = false;
        String fatalErrorMsg = null;

        try {
            for (int i = 0; i < jobIds.size(); i++) {
                if (stopRequested.get()) {
                    break;
                }

                Long jobId = jobIds.get(i);
                synchronized (stateLock) {
                    this.currentJobId = jobId;
                }

                try {
                    JobModerationService.BatchItemResult itemResult = jobModerationService.checkJobForBatch(jobId);

                    synchronized (stateLock) {
                        switch (itemResult.outcome()) {
                            case SUCCEEDED -> succeeded++;
                            case FAILED -> {
                                failed++;
                                recordErrorLocked(jobId, itemResult.errorMessage());
                            }
                            case SKIPPED -> skipped++;
                        }
                        this.currentJobId = null;
                    }
                } catch (DataAccessException dbEx) {
                    log.error("Lỗi Database khi xử lý chấm điểm AI hàng loạt cho job {}: {}", jobId, dbEx.getMessage(), dbEx);
                    stoppedByFatalError = true;
                    fatalErrorMsg = "Dừng khẩn cấp do lỗi cơ sở dữ liệu: " + safeMessage(dbEx);
                    synchronized (stateLock) {
                        this.currentJobId = null;
                        recordErrorLocked(jobId, fatalErrorMsg);
                    }
                    break;
                } catch (Throwable sysEx) {
                    log.error("Lỗi hệ thống nghiêm trọng khi xử lý chấm điểm AI hàng loạt cho job {}: {}", jobId, sysEx.getMessage(), sysEx);
                    stoppedByFatalError = true;
                    fatalErrorMsg = "Dừng khẩn cấp do lỗi hệ thống: " + safeMessage(sysEx);
                    synchronized (stateLock) {
                        this.currentJobId = null;
                        recordErrorLocked(jobId, fatalErrorMsg);
                    }
                    break;
                }

                if (stopRequested.get()) {
                    break;
                }

                if (delayMs > 0 && i < jobIds.size() - 1) {
                    sleepInterruptibly(delayMs);
                }
            }
        } finally {
            synchronized (stateLock) {
                this.currentJobId = null;
                this.finishedAt = LocalDateTime.now();
                if (stoppedByFatalError) {
                    this.status = BatchStatus.STOPPED;
                    this.stopReason = fatalErrorMsg;
                } else if (stopRequested.get()) {
                    this.status = BatchStatus.STOPPED;
                    if (this.stopReason == null) {
                        this.stopReason = "Đã dừng theo yêu cầu của Quản trị viên";
                    }
                } else {
                    this.status = BatchStatus.COMPLETED;
                }
            }
        }
    }

    private void sleepInterruptibly(long delayMs) {
        synchronized (sleepMonitor) {
            if (stopRequested.get()) {
                return;
            }
            try {
                sleepMonitor.wait(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stopRequested.set(true);
            }
        }
    }

    private void recordErrorLocked(Long jobId, String message) {
        if (recentErrors.size() >= MAX_RECENT_ERRORS) {
            recentErrors.removeFirst();
        }
        recentErrors.addLast(new BatchErrorItem(jobId, safeMessage(message), LocalDateTime.now()));
    }

    private String safeMessage(Throwable ex) {
        return safeMessage(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
    }

    private String safeMessage(String msg) {
        if (msg == null || msg.isBlank()) {
            return "Lỗi không xác định";
        }
        return msg.length() > 300 ? msg.substring(0, 300) + "..." : msg;
    }

    private BatchModerationStatusResponse buildSnapshotLocked() {
        int processed = succeeded + failed + skipped;
        int remaining = Math.max(0, total - processed);
        return new BatchModerationStatusResponse(
                status.name(),
                total,
                processed,
                succeeded,
                failed,
                skipped,
                remaining,
                currentJobId,
                startedAt,
                finishedAt,
                startedByEmail,
                stopReason,
                new ArrayList<>(recentErrors)
        );
    }

    @PreDestroy
    public void shutdown() {
        stopRequested.set(true);
        synchronized (sleepMonitor) {
            sleepMonitor.notifyAll();
        }
        batchExecutor.shutdown();
    }
}
