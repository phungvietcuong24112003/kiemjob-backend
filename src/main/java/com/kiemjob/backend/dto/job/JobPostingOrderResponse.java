package com.kiemjob.backend.dto.job;

import com.kiemjob.backend.entity.JobPostingOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JobPostingOrderResponse {
    private Long id;
    private Long jobId;
    private String jobTitle;
    private Long companyId;
    private String companyName;
    private Long recruiterId;
    private String orderType;
    private Integer durationDays;
    private Long pricePerDay;
    private Long totalAmount;
    private Long verifiedAmount;
    private String status;
    private String reconciliationStatus;
    private String refundStatus;
    private String paymentMethod;
    private LocalDateTime paymentDeadline;
    private String vnpTxnRef;
    private String vnpTransactionNo;
    private String vnpBankCode;
    private String vnpPayDate;
    private LocalDateTime approvedAt;
    private LocalDateTime paidAt;
    private LocalDateTime displayStartAt;
    private LocalDateTime adminActivatedAt;
    private String activationReason;
    private String reconciliationNotes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static JobPostingOrderResponse fromEntity(JobPostingOrder entity) {
        if (entity == null) {
            return null;
        }
        JobPostingOrderResponse resp = new JobPostingOrderResponse();
        resp.setId(entity.getId());
        if (entity.getJobPost() != null) {
            resp.setJobId(entity.getJobPost().getId());
            resp.setJobTitle(entity.getJobPost().getTitle());
        }
        if (entity.getCompany() != null) {
            resp.setCompanyId(entity.getCompany().getId());
            resp.setCompanyName(entity.getCompany().getName());
        }
        if (entity.getRecruiter() != null) {
            resp.setRecruiterId(entity.getRecruiter().getId());
        }
        resp.setOrderType(entity.getOrderType());
        resp.setDurationDays(entity.getDurationDays());
        resp.setPricePerDay(entity.getPricePerDay());
        resp.setTotalAmount(entity.getTotalAmount());
        resp.setVerifiedAmount(entity.getVerifiedAmount());
        resp.setStatus(entity.getStatus());
        resp.setReconciliationStatus(entity.getReconciliationStatus());
        resp.setRefundStatus(entity.getRefundStatus());
        resp.setPaymentMethod(entity.getPaymentMethod());
        resp.setPaymentDeadline(entity.getPaymentDeadline());
        resp.setVnpTxnRef(entity.getVnpTxnRef());
        resp.setVnpTransactionNo(entity.getVnpTransactionNo());
        resp.setVnpBankCode(entity.getVnpBankCode());
        resp.setVnpPayDate(entity.getVnpPayDate());
        resp.setApprovedAt(entity.getApprovedAt());
        resp.setPaidAt(entity.getPaidAt());
        resp.setDisplayStartAt(entity.getDisplayStartAt());
        resp.setAdminActivatedAt(entity.getAdminActivatedAt());
        resp.setActivationReason(entity.getActivationReason());
        resp.setReconciliationNotes(entity.getReconciliationNotes());
        resp.setCreatedAt(entity.getCreatedAt());
        resp.setUpdatedAt(entity.getUpdatedAt());
        return resp;
    }
}
