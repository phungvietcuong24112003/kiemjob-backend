package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.admin.AdminAccountResponse;
import com.kiemjob.backend.dto.admin.AdminStatsResponse;
import com.kiemjob.backend.dto.feedback.FeedbackResponse;
import com.kiemjob.backend.dto.feedback.FeedbackStatsResponse;
import com.kiemjob.backend.service.AdminService;
import com.kiemjob.backend.service.FeedbackService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final FeedbackService feedbackService;

    @GetMapping("/stats")
    public AdminStatsResponse getStats() {
        return adminService.getStats();
    }

    @GetMapping("/accounts")
    public List<AdminAccountResponse> getAccounts() {
        return adminService.getAccounts();
    }

    @PatchMapping("/accounts/{id}/toggle-verify")
    public AdminAccountResponse toggleAccountVerify(@PathVariable Long id) {
        return adminService.toggleAccountVerify(id);
    }

    // ==================== QUẢN LÝ GÓP Ý & PHẢN HỒI ====================

    @GetMapping("/feedbacks")
    public List<FeedbackResponse> getFeedbacks() {
        return feedbackService.getAllFeedbacks();
    }

    @GetMapping("/feedbacks/stats")
    public FeedbackStatsResponse getFeedbackStats() {
        return feedbackService.getStats();
    }

    @DeleteMapping("/feedbacks/{id}")
    public ResponseEntity<?> deleteFeedback(@PathVariable Long id) {
        feedbackService.deleteFeedback(id);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Đã xóa góp ý thành công."
        ));
    }
}
