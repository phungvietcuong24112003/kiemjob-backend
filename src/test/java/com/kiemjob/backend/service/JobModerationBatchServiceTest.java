package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.config.ai.AiModerationProperties;
import com.kiemjob.backend.dto.ai.AiLabelResult;
import com.kiemjob.backend.dto.ai.AiModerationResponse;
import com.kiemjob.backend.dto.moderation.BatchModerationStatusResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.JobDetail;
import com.kiemjob.backend.entity.JobModeration;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.JobDetailRepository;
import com.kiemjob.backend.repository.JobModerationRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.RecruiterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class JobModerationBatchServiceTest {

    private AccountRepository accountRepository;
    private JobPostRepository jobPostRepository;
    private JobDetailRepository jobDetailRepository;
    private JobModerationRepository jobModerationRepository;
    private AiModerationService aiModerationService;
    private JobModerationService jobModerationService;
    private JobModerationBatchService batchService;

    @BeforeEach
    void setUp() {
        jobPostRepository = mock(JobPostRepository.class);
        jobDetailRepository = mock(JobDetailRepository.class);
        jobModerationRepository = mock(JobModerationRepository.class);
        aiModerationService = mock(AiModerationService.class);
        accountRepository = mock(AccountRepository.class);
        RecruiterRepository recruiterRepository = mock(RecruiterRepository.class);

        PlatformTransactionManager txManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {}

            @Override
            public void rollback(TransactionStatus status) {}
        };

        jobModerationService = new JobModerationService(
                jobPostRepository,
                jobDetailRepository,
                jobModerationRepository,
                aiModerationService,
                new ObjectMapper(),
                accountRepository,
                recruiterRepository,
                txManager
        );

        AiModerationProperties props = new AiModerationProperties();
        props.setBatchDelayMs(10);

        batchService = new JobModerationBatchService(jobPostRepository, jobModerationService, props);

        when(jobModerationRepository.save(any(JobModeration.class))).thenAnswer(inv -> {
            JobModeration m = inv.getArgument(0);
            m.setId(100L);
            return m;
        });
    }

    private JobPost createPendingJob(Long id, String title) {
        JobPost jp = new JobPost();
        jp.setId(id);
        jp.setTitle(title);
        jp.setStatus("draft");
        jp.setModerationStatus("PENDING_REVIEW");
        return jp;
    }

    private AiModerationResponse safeAiResponse(String title) {
        return new AiModerationResponse(title, Map.of(
                "UPFRONT_FEE_REQUEST", new AiLabelResult(0, 0.01),
                "JOB_SCAM", new AiLabelResult(0, 0.02),
                "PYRAMID_INVEST", new AiLabelResult(0, 0.01),
                "TOXIC_CONTENT", new AiLabelResult(0, 0.01),
                "DISCRIMINATION", new AiLabelResult(0, 0.01),
                "SPAM_ADS", new AiLabelResult(0, 0.01)
        ));
    }

    @Test
    void batchProcessesSequentiallyAndContinuesOnAiError() throws Exception {
        JobPost job1 = createPendingJob(1L, "Java Dev");
        JobPost job2 = createPendingJob(2L, "Scam Job");
        JobPost job3 = createPendingJob(3L, "React Dev");

        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(1L, 2L, 3L));
        when(jobPostRepository.findById(1L)).thenReturn(Optional.of(job1));
        when(jobPostRepository.findById(2L)).thenReturn(Optional.of(job2));
        when(jobPostRepository.findById(3L)).thenReturn(Optional.of(job3));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(any())).thenReturn(List.of());

        AtomicInteger concurrentCalls = new AtomicInteger(0);
        AtomicInteger maxConcurrent = new AtomicInteger(0);

        when(aiModerationService.moderate(anyString(), anyString())).thenAnswer(inv -> {
            int current = concurrentCalls.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, current));
            try {
                String title = inv.getArgument(0);
                if ("Scam Job".equals(title)) {
                    throw new RuntimeException("AI Service timeout");
                }
                return safeAiResponse(title);
            } finally {
                concurrentCalls.decrementAndGet();
            }
        });

        BatchModerationStatusResponse initial = batchService.startBatch("admin@kiemjob.vn");
        assertEquals("RUNNING", initial.status());
        assertEquals(3, initial.total());

        // Không cho phép chạy trùng
        ResponseStatusException conflictEx = assertThrows(ResponseStatusException.class,
                () -> batchService.startBatch("admin2@kiemjob.vn"));
        assertEquals(409, conflictEx.getStatusCode().value());

        // Chờ batch hoàn tất
        BatchModerationStatusResponse finalStatus = waitUntilFinished();
        assertEquals("COMPLETED", finalStatus.status());
        assertEquals(3, finalStatus.total());
        assertEquals(3, finalStatus.processed());
        assertEquals(2, finalStatus.succeeded());
        assertEquals(1, finalStatus.failed());
        assertEquals(0, finalStatus.skipped());
        assertEquals(0, finalStatus.remaining());
        assertEquals(1, maxConcurrent.get(), "Chỉ tối đa 1 request AI chạy tại một thời điểm");
    }

    @Test
    void batchSkipsSavingWhenContentChangesDuringAiCall() throws Exception {
        JobPost job1Before = createPendingJob(10L, "Old Title");
        JobPost job1After = createPendingJob(10L, "New Edited Title");

        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(10L));
        when(jobPostRepository.findById(10L)).thenReturn(Optional.of(job1Before), Optional.of(job1After));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(10L)).thenReturn(List.of());
        when(aiModerationService.moderate(anyString(), anyString())).thenReturn(safeAiResponse("Old Title"));

        batchService.startBatch("admin@kiemjob.vn");
        BatchModerationStatusResponse finalStatus = waitUntilFinished();

        assertEquals("COMPLETED", finalStatus.status());
        assertEquals(1, finalStatus.skipped());
        assertEquals(0, finalStatus.succeeded());
        verify(jobModerationRepository, never()).save(any());
    }

    @Test
    void batchStopsSafelyOnDatabaseError() throws Exception {
        JobPost job1 = createPendingJob(1L, "Job 1");
        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(1L, 2L));
        when(jobPostRepository.findById(1L)).thenReturn(Optional.of(job1));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(1L)).thenReturn(List.of());
        when(aiModerationService.moderate(anyString(), anyString())).thenReturn(safeAiResponse("Job 1"));
        when(jobModerationRepository.save(any())).thenThrow(new DataAccessResourceFailureException("DB connection lost"));

        batchService.startBatch("admin@kiemjob.vn");
        BatchModerationStatusResponse finalStatus = waitUntilFinished();

        assertEquals("STOPPED", finalStatus.status());
        assertNotNull(finalStatus.stopReason());
        assertTrue(finalStatus.stopReason().contains("cơ sở dữ liệu"));
        // Không gọi AI cho job 2 sau khi DB lỗi ở job 1
        verify(aiModerationService, times(1)).moderate(anyString(), anyString());
    }

    @Test
    void batchGracefulStopWaitsForInFlightRequest() throws Exception {
        JobPost job1 = createPendingJob(1L, "Job 1");
        JobPost job2 = createPendingJob(2L, "Job 2");

        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(1L, 2L));
        when(jobPostRepository.findById(1L)).thenReturn(Optional.of(job1));
        when(jobPostRepository.findById(2L)).thenReturn(Optional.of(job2));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(any())).thenReturn(List.of());

        CountDownLatch aiStarted = new CountDownLatch(1);
        CountDownLatch allowAiFinish = new CountDownLatch(1);

        when(aiModerationService.moderate(anyString(), anyString())).thenAnswer(inv -> {
            aiStarted.countDown();
            allowAiFinish.await(2, TimeUnit.SECONDS);
            return safeAiResponse(inv.getArgument(0));
        });

        batchService.startBatch("admin@kiemjob.vn");
        assertTrue(aiStarted.await(2, TimeUnit.SECONDS));

        BatchModerationStatusResponse stopping = batchService.stopBatch();
        assertEquals("STOPPING", stopping.status());

        allowAiFinish.countDown();
        BatchModerationStatusResponse stopped = waitUntilFinished();

        assertEquals("STOPPED", stopped.status());
        assertEquals(1, stopped.processed());
        assertEquals(1, stopped.succeeded());
        assertEquals(1, stopped.remaining());
        verify(jobModerationRepository, times(1)).save(any());
    }

    @Test
    void singleCheckReturns409WhenBatchHoldsAiLockOver3Seconds() throws Exception {
        JobPost job1 = createPendingJob(1L, "Batch Job");
        JobPost job2 = createPendingJob(2L, "Manual Job");

        Account admin = new Account();
        admin.setId(99L);
        admin.setEmail("admin@kiemjob.vn");
        admin.setRole("admin");
        when(accountRepository.findByEmailIgnoreCase("admin@kiemjob.vn")).thenReturn(Optional.of(admin));

        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(1L));
        when(jobPostRepository.findById(1L)).thenReturn(Optional.of(job1));
        when(jobPostRepository.findById(2L)).thenReturn(Optional.of(job2));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(any())).thenReturn(List.of());

        CountDownLatch batchHoldingLock = new CountDownLatch(1);
        CountDownLatch releaseBatch = new CountDownLatch(1);
        AtomicInteger concurrentCalls = new AtomicInteger(0);
        AtomicInteger maxConcurrent = new AtomicInteger(0);

        when(aiModerationService.moderate(anyString(), anyString())).thenAnswer(inv -> {
            int cur = concurrentCalls.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            try {
                batchHoldingLock.countDown();
                releaseBatch.await(5, TimeUnit.SECONDS);
                return safeAiResponse(inv.getArgument(0));
            } finally {
                concurrentCalls.decrementAndGet();
            }
        });

        batchService.startBatch("admin@kiemjob.vn");
        assertTrue(batchHoldingLock.await(2, TimeUnit.SECONDS));

        // Khi batch đang giữ aiExecutionLock > 3s, request chấm thủ công phải bị từ chối với 409 Conflict
        ResponseStatusException conflictEx = assertThrows(ResponseStatusException.class,
                () -> jobModerationService.checkJob(2L, "admin@kiemjob.vn"));
        assertEquals(409, conflictEx.getStatusCode().value());

        releaseBatch.countDown();
        BatchModerationStatusResponse done = waitUntilFinished();
        assertEquals("COMPLETED", done.status());
        assertEquals(1, maxConcurrent.get());
        verify(aiModerationService, times(1)).moderate(anyString(), anyString());
    }

    @Test
    void batchSkipsSavingErrorWhenContentChangesDuringTimeout() throws Exception {
        JobPost jobBefore = createPendingJob(20L, "Original Title");
        JobPost jobAfter = createPendingJob(20L, "Edited Title During Timeout");

        when(jobPostRepository.findPendingJobIdsForAiModeration()).thenReturn(List.of(20L));
        when(jobPostRepository.findById(20L)).thenReturn(Optional.of(jobBefore), Optional.of(jobAfter));
        when(jobDetailRepository.findByJobPost_IdOrderByIdAsc(20L)).thenReturn(List.of());
        when(aiModerationService.moderate(anyString(), anyString()))
                .thenThrow(new RuntimeException("Read timed out"));

        batchService.startBatch("admin@kiemjob.vn");
        BatchModerationStatusResponse finalStatus = waitUntilFinished();

        assertEquals("COMPLETED", finalStatus.status());
        assertEquals(1, finalStatus.skipped());
        assertEquals(0, finalStatus.failed());
        assertEquals(0, finalStatus.succeeded());
        verify(jobModerationRepository, never()).save(any());
    }

    private BatchModerationStatusResponse waitUntilFinished() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            BatchModerationStatusResponse s = batchService.getStatus();
            if ("COMPLETED".equals(s.status()) || "STOPPED".equals(s.status())) {
                return s;
            }
            Thread.sleep(20);
        }
        fail("Batch did not finish in time");
        return null;
    }
}
