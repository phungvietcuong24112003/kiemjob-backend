package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "job_posting_orders")
public class JobPostingOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_post_id", nullable = false)
    private JobPost jobPost;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recruiter_id", nullable = false)
    private Recruiter recruiter;

    @Column(name = "order_type", nullable = false, length = 20)
    private String orderType = "NEW_POST"; // NEW_POST, RENEWAL

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays;

    @Column(name = "price_per_day", nullable = false)
    private Long pricePerDay = 1000L;

    @Column(name = "total_amount", nullable = false)
    private Long totalAmount;

    @Column(name = "verified_amount")
    private Long verifiedAmount;

    // TRỤC 1: TRẠNG THÁI THANH TOÁN (pending, paid, cancelled, failed)
    @Column(name = "status", nullable = false, length = 20)
    private String status = "pending";

    // TRỤC 2: TRẠNG THÁI ĐỐI SOÁT
    @Column(name = "reconciliation_status", nullable = false, length = 30)
    private String reconciliationStatus = "NONE";

    // TRỤC 3: TRẠNG THÁI HOÀN TIỀN
    @Column(name = "refund_status", nullable = false, length = 20)
    private String refundStatus = "NONE";

    @Column(name = "payment_method", length = 20)
    private String paymentMethod = "vnpay";

    @Column(name = "payment_deadline", nullable = false)
    private LocalDateTime paymentDeadline;

    @Column(name = "vnp_txn_ref", length = 100)
    private String vnpTxnRef;

    @Column(name = "vnp_transaction_no", length = 100)
    private String vnpTransactionNo;

    @Column(name = "vnp_bank_code", length = 20)
    private String vnpBankCode;

    @Column(name = "vnp_pay_date", length = 20)
    private String vnpPayDate;

    @Column(name = "idempotency_key", length = 100, unique = true)
    private String idempotencyKey;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admin_approved_by")
    private Account adminApprovedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    // Các trường Audit cho Kích hoạt thủ công
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admin_activated_by")
    private Account adminActivatedBy;

    @Column(name = "admin_activated_at")
    private LocalDateTime adminActivatedAt;

    @Column(name = "activation_reason", columnDefinition = "TEXT")
    private String activationReason;

    @Column(name = "display_start_at")
    private LocalDateTime displayStartAt;

    // Các trường Audit cho Hoàn tiền & Đối soát
    @Column(name = "refund_amount")
    private Long refundAmount;

    @Column(name = "refund_reason", columnDefinition = "TEXT")
    private String refundReason;

    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    @Column(name = "reconciliation_notes", columnDefinition = "TEXT")
    private String reconciliationNotes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
        if (reconciliationStatus == null) {
            reconciliationStatus = "NONE";
        }
        if (refundStatus == null) {
            refundStatus = "NONE";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
