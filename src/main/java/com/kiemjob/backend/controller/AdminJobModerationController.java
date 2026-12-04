package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.moderation.BatchModerationStatusResponse;
import com.kiemjob.backend.service.JobModerationBatchService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/job-moderations/batch")
@PreAuthorize("hasRole('ADMIN')")
public class AdminJobModerationController {

    private final JobModerationBatchService batchService;

    public AdminJobModerationController(JobModerationBatchService batchService) {
        this.batchService = batchService;
    }

    @PostMapping("/start")
    public ResponseEntity<BatchModerationStatusResponse> startBatch(Authentication authentication) {
        String email = authentication != null ? authentication.getName() : null;
        BatchModerationStatusResponse response = batchService.startBatch(email);
        HttpStatus httpStatus = "RUNNING".equals(response.status()) ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(httpStatus).body(response);
    }

    @PostMapping("/stop")
    public ResponseEntity<BatchModerationStatusResponse> stopBatch() {
        return ResponseEntity.ok(batchService.stopBatch());
    }

    @GetMapping("/status")
    public ResponseEntity<BatchModerationStatusResponse> getStatus() {
        return ResponseEntity.ok(batchService.getStatus());
    }
}
