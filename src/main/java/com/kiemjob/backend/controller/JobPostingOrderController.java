package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.job.AdminModerateJobRequest;
import com.kiemjob.backend.dto.job.JobPostResponse;
import com.kiemjob.backend.dto.job.JobPostingOrderResponse;
import com.kiemjob.backend.dto.job.JobPostingQuotaResponse;
import com.kiemjob.backend.dto.job.ManualActivationRequest;
import com.kiemjob.backend.dto.job.RenewalJobRequest;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.JobPostService;
import com.kiemjob.backend.service.JobPostingOrderService;
import com.kiemjob.backend.service.JobPostingQuotaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class JobPostingOrderController {

    private final JobPostingQuotaService quotaService;
    private final JobPostingOrderService orderService;
    private final JobPostService jobPostService;
    private final CurrentUserService currentUserService;

    /**
     * Lấy thông tin hạn mức đăng tin FREE của công ty hiện tại
     */
    @GetMapping("/api/job-posts/quota")
    @PreAuthorize("hasRole('RECRUITER')")
    public ResponseEntity<JobPostingQuotaResponse> getMyCompanyQuota() {
        Recruiter recruiter = currentUserService.requireRecruiter();
        if (recruiter.getCompanyId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhà tuyển dụng chưa được gắn với công ty nào");
        }
        JobPostingQuotaResponse quota = quotaService.getCompanyQuota(recruiter.getCompanyId());
        return ResponseEntity.ok(quota);
    }

    /**
     * Lấy đơn hàng mới nhất liên quan tới một tin tuyển dụng
     */
    @GetMapping("/api/job-posting-orders/by-job/{jobId}")
    @PreAuthorize("hasAnyRole('RECRUITER', 'ADMIN')")
    public ResponseEntity<JobPostingOrderResponse> getLatestOrderByJobId(@PathVariable Long jobId) {
        JobPostingOrderResponse order = orderService.getLatestOrderByJobId(jobId);
        if (order == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(order);
    }

    /**
     * Tạo URL thanh toán VNPay cho đơn hàng đăng tin / gia hạn
     */
    @PostMapping("/api/job-posting-orders/{id}/create-payment")
    @PreAuthorize("hasRole('RECRUITER')")
    public ResponseEntity<Map<String, String>> createPaymentUrl(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        Recruiter recruiter = currentUserService.requireRecruiter();
        String clientIp = getClientIp(request);
        String paymentUrl = orderService.createPaymentUrl(id, clientIp, recruiter);
        return ResponseEntity.ok(Map.of("paymentUrl", paymentUrl));
    }

    /**
     * Recruiter tạo đơn gia hạn tin tuyển dụng trả phí
     */
    @PostMapping("/api/job-posts/{jobId}/renew")
    @PreAuthorize("hasRole('RECRUITER')")
    public ResponseEntity<JobPostingOrderResponse> renewJobPost(
            @PathVariable Long jobId,
            @Valid @RequestBody RenewalJobRequest request
    ) {
        Recruiter recruiter = currentUserService.requireRecruiter();
        JobPostingOrderResponse order = orderService.createRenewalOrder(jobId, request, recruiter);
        return ResponseEntity.status(HttpStatus.CREATED).body(order);
    }

    /**
     * Quản trị viên duyệt hoặc từ chối tin tuyển dụng
     */
    @PostMapping("/api/admin/job-posts/{id}/moderate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<JobPostResponse> moderateJobPost(
            @PathVariable Long id,
            @Valid @RequestBody AdminModerateJobRequest request
    ) {
        JobPostResponse response = jobPostService.adminModerateJob(id, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Quản trị viên lấy danh sách các đơn hàng cần đối soát
     */
    @GetMapping("/api/admin/job-posting-orders/reconciliation")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Page<JobPostingOrderResponse>> getReconciliationOrders(
            @PageableDefault(size = 20) Pageable pageable
    ) {
        Page<JobPostingOrderResponse> page = orderService.getReconciliationOrders(pageable);
        return ResponseEntity.ok(page);
    }

    /**
     * Quản trị viên kích hoạt thủ công cho đơn đối soát (PAID_AFTER_EXPIRED, v.v.)
     */
    @PostMapping("/api/admin/job-posting-orders/{id}/manual-activate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<JobPostingOrderResponse> manualActivateOrder(
            @PathVariable Long id,
            @Valid @RequestBody ManualActivationRequest request
    ) {
        Account adminAccount = currentUserService.requireAccount();
        JobPostingOrderResponse response = orderService.manualActivateOrder(
                id,
                request.getReason(),
                request.getDurationDays(),
                adminAccount
        );
        return ResponseEntity.ok(response);
    }

    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return (ip != null && !ip.isBlank() && !"0:0:0:0:0:0:0:1".equals(ip) && !ip.contains(":")) ? ip : "127.0.0.1";
    }
}
