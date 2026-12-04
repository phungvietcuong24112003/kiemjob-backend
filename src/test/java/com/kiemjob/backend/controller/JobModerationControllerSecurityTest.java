package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.moderation.BatchModerationStatusResponse;
import com.kiemjob.backend.dto.moderation.JobModerationResponse;
import com.kiemjob.backend.service.JobModerationBatchService;
import com.kiemjob.backend.service.JobModerationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Kiểm tra phân quyền @PreAuthorize trên 4 API kiểm duyệt AI:
 * - POST /api/job-posts/{jobId}/moderation/check
 * - POST /api/admin/job-moderations/batch/start
 * - POST /api/admin/job-moderations/batch/stop
 * - GET  /api/admin/job-moderations/batch/status
 */
@SpringJUnitConfig(classes = JobModerationControllerSecurityTest.TestConfig.class)
class JobModerationControllerSecurityTest {

    @Configuration
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        JobModerationService jobModerationService() {
            JobModerationService mock = mock(JobModerationService.class);
            when(mock.checkJob(eq(1L), any())).thenReturn(
                    new JobModerationResponse(10L, 1L, Map.of(), "passed", null, null, null)
            );
            return mock;
        }

        @Bean
        JobModerationBatchService jobModerationBatchService() {
            JobModerationBatchService mock = mock(JobModerationBatchService.class);
            BatchModerationStatusResponse status = new BatchModerationStatusResponse(
                    "IDLE", 0, 0, 0, 0, 0, 0, null, null, null, null, null, List.of()
            );
            when(mock.startBatch(any())).thenReturn(status);
            when(mock.stopBatch()).thenReturn(status);
            when(mock.getStatus()).thenReturn(status);
            return mock;
        }

        @Bean
        JobModerationController jobModerationController(JobModerationService jobModerationService) {
            return new JobModerationController(jobModerationService);
        }

        @Bean
        AdminJobModerationController adminJobModerationController(JobModerationBatchService batchService) {
            return new AdminJobModerationController(batchService);
        }
    }

    @Autowired
    private JobModerationController jobModerationController;

    @Autowired
    private AdminJobModerationController adminJobModerationController;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authenticateAs(String email, String role) {
        Authentication auth = new UsernamePasswordAuthenticationToken(
                email,
                "N/A",
                List.of(new SimpleGrantedAuthority(role))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
        return auth;
    }

    @Test
    void recruiterIsForbiddenFromAllFourModerationEndpoints() {
        Authentication auth = authenticateAs("recruiter@kiemjob.vn", "ROLE_RECRUITER");

        assertThrows(AccessDeniedException.class, () -> jobModerationController.checkJob(1L, auth));
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.startBatch(auth));
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.stopBatch());
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.getStatus());
    }

    @Test
    void candidateIsForbiddenFromAllFourModerationEndpoints() {
        Authentication auth = authenticateAs("candidate@kiemjob.vn", "ROLE_CANDIDATE");

        assertThrows(AccessDeniedException.class, () -> jobModerationController.checkJob(1L, auth));
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.startBatch(auth));
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.stopBatch());
        assertThrows(AccessDeniedException.class, () -> adminJobModerationController.getStatus());
    }

    @Test
    void adminCanAccessAllFourModerationEndpoints() {
        Authentication auth = authenticateAs("admin@kiemjob.vn", "ROLE_ADMIN");

        assertNotNull(jobModerationController.checkJob(1L, auth));
        assertEquals(200, adminJobModerationController.startBatch(auth).getStatusCode().value());
        assertEquals(200, adminJobModerationController.stopBatch().getStatusCode().value());
        assertEquals(200, adminJobModerationController.getStatus().getStatusCode().value());
    }
}
