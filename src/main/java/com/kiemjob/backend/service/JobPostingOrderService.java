package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.job.JobPostingOrderResponse;
import com.kiemjob.backend.dto.job.RenewalJobRequest;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.JobPostingOrder;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobPostingOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobPostingOrderService {

    public static final long PRICE_PER_DAY = 1000L;
    private static final DateTimeFormatter VNPAY_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final JobPostingOrderRepository orderRepository;
    private final JobPostRepository jobPostRepository;
    private final CompanyRepository companyRepository;
    private final VnPayService vnPayService;
    private final CompanyService companyService;

    /**
     * Tạo đơn hàng cho tin PAID đã được Admin phê duyệt.
     * Thứ tự khóa: Company -> JobPost -> Order
     */
    @Transactional
    public JobPostingOrder createOrderForApprovedPaidJob(JobPost jobPost, Account adminAccount) {
        if (jobPost == null || jobPost.getCompany() == null || jobPost.getPostedBy() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu tin tuyển dụng không hợp lệ để tạo đơn");
        }

        // Tái sử dụng đơn pending chưa quá hạn nếu đã tồn tại
        JobPostingOrder existing = orderRepository.findFirstByJobPost_IdAndStatus(jobPost.getId(), "pending").orElse(null);
        if (existing != null && existing.getPaymentDeadline().isAfter(LocalDateTime.now())) {
            log.info("Reuse existing pending order #{} for JobPost #{}", existing.getId(), jobPost.getId());
            return existing;
        }

        int durationDays = (jobPost.getDurationDays() != null && jobPost.getDurationDays() >= 3)
                ? jobPost.getDurationDays() : 30;
        long totalAmount = durationDays * PRICE_PER_DAY;

        JobPostingOrder order = new JobPostingOrder();
        order.setJobPost(jobPost);
        order.setCompany(jobPost.getCompany());
        order.setRecruiter(jobPost.getPostedBy());
        order.setOrderType("NEW_POST");
        order.setDurationDays(durationDays);
        order.setPricePerDay(PRICE_PER_DAY);
        order.setTotalAmount(totalAmount);
        order.setStatus("pending");
        order.setReconciliationStatus("NONE");
        order.setRefundStatus("NONE");
        order.setPaymentDeadline(LocalDateTime.now().plusHours(48));
        order.setVnpTxnRef("JOBPOST_" + jobPost.getId() + "_" + System.currentTimeMillis());
        order.setAdminApprovedBy(adminAccount);
        order.setApprovedAt(LocalDateTime.now());

        JobPostingOrder saved = orderRepository.save(order);
        log.info("Created JobPostingOrder #{} for JobPost #{} ({} days, {} VND)",
                saved.getId(), jobPost.getId(), durationDays, totalAmount);
        return saved;
    }

    /**
     * Recruiter tạo đơn gia hạn tin PAID.
     * Thứ tự khóa: Company -> JobPost.
     */
    @Transactional
    public JobPostingOrderResponse createRenewalOrder(Long jobId, RenewalJobRequest request, Recruiter recruiter) {
        if (jobId == null || request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Yêu cầu gia hạn không hợp lệ");
        }

        Long companyId = jobPostRepository.findCompanyIdByJobId(jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng #" + jobId));

        if (recruiter.getCompanyId() == null || !recruiter.getCompanyId().equals(companyId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thao tác trên tin tuyển dụng này");
        }

        // 1. Khóa Company
        Company company = companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công ty #" + companyId));
        if (company.isDeleted()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CompanyService.DELETED_COMPANY_FORBIDDEN_MSG);
        }

        // 2. Khóa JobPost
        JobPost jobPost = jobPostRepository.findByIdWithLock(jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng #" + jobId));

        if (!"PAID".equalsIgnoreCase(jobPost.getPostingType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ có thể gia hạn tin đăng trả phí (PAID)");
        }

        if (!"open".equalsIgnoreCase(jobPost.getStatus()) && !"expired".equalsIgnoreCase(jobPost.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tin tuyển dụng phải ở trạng thái đang mở hoặc đã hết hạn mới có thể gia hạn");
        }

        // Kiểm tra xem đã có đơn pending nào cho tin này không
        JobPostingOrder existingPending = orderRepository.findFirstByJobPost_IdAndStatus(jobId, "pending").orElse(null);
        if (existingPending != null) {
            if (existingPending.getPaymentDeadline().isAfter(LocalDateTime.now())) {
                return JobPostingOrderResponse.fromEntity(existingPending);
            } else {
                existingPending.setStatus("cancelled");
                orderRepository.save(existingPending);
            }
        }

        int durationDays = request.getDurationDays();
        long totalAmount = durationDays * PRICE_PER_DAY;

        JobPostingOrder order = new JobPostingOrder();
        order.setJobPost(jobPost);
        order.setCompany(jobPost.getCompany());
        order.setRecruiter(recruiter);
        order.setOrderType("RENEWAL");
        order.setDurationDays(durationDays);
        order.setPricePerDay(PRICE_PER_DAY);
        order.setTotalAmount(totalAmount);
        order.setStatus("pending");
        order.setReconciliationStatus("NONE");
        order.setRefundStatus("NONE");
        order.setPaymentDeadline(LocalDateTime.now().plusHours(48));
        order.setVnpTxnRef("JOBPOST_RENEW_" + jobPost.getId() + "_" + System.currentTimeMillis());

        JobPostingOrder saved = orderRepository.save(order);
        log.info("Created Renewal JobPostingOrder #{} for JobPost #{} ({} days, {} VND)",
                saved.getId(), jobPost.getId(), durationDays, totalAmount);

        return JobPostingOrderResponse.fromEntity(saved);
    }

    /**
     * Tạo URL thanh toán VNPay cho đơn hàng đăng tin / gia hạn
     */
    @Transactional
    public String createPaymentUrl(Long orderId, String clientIp, Recruiter recruiter) {
        JobPostingOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng #" + orderId));

        if (recruiter.getCompanyId() == null || !recruiter.getCompanyId().equals(order.getCompany().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thanh toán đơn hàng này");
        }

        if (!"pending".equalsIgnoreCase(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đơn hàng không ở trạng thái chờ thanh toán");
        }

        if (order.getPaymentDeadline().isBefore(LocalDateTime.now())) {
            order.setStatus("cancelled");
            orderRepository.save(order);
            throw new ResponseStatusException(HttpStatus.GONE, "Đơn hàng đã hết hạn thanh toán (quá 48h). Vui lòng tạo đơn mới.");
        }

        // Cập nhật vnpTxnRef duy nhất cho mỗi lần ấn thanh toán để tránh trùng TxnRef ở sandbox
        String txnRef = "JOBPOST_" + order.getId() + "_" + System.currentTimeMillis();
        order.setVnpTxnRef(txnRef);
        orderRepository.save(order);

        String orderInfo = "Thanh toan tin #" + order.getJobPost().getId() + " (" + order.getDurationDays() + " ngay)";
        return vnPayService.createCustomPaymentUrl(txnRef, order.getTotalAmount(), orderInfo, clientIp);
    }

    /**
     * Xử lý VNPay IPN dành cho JobPostingOrder (bắt đầu bằng JOBPOST_)
     * Tuân thủ thứ tự khóa: Company -> JobPost -> Order.
     */
    @Transactional
    public ResponseEntity<Map<String, String>> processIpn(Map<String, String> params) {
        Map<String, String> result = new HashMap<>();

        // 1. Kiểm tra chữ ký
        boolean isValid = vnPayService.verifySignature(params);
        if (!isValid) {
            result.put("RspCode", "97");
            result.put("Message", "Invalid Checksum");
            return ResponseEntity.ok(result);
        }

        String txnRef = params.get("vnp_TxnRef");
        JobPostingOrder order = orderRepository.findByVnpTxnRef(txnRef).orElse(null);
        if (order == null) {
            log.warn("JobPostingOrder not found for txnRef: {}", txnRef);
            result.put("RspCode", "01");
            result.put("Message", "Order not Found");
            return ResponseEntity.ok(result);
        }

        // 2. Khóa tuần tự Company -> JobPost -> Order
        Long companyId = order.getCompany().getId();
        Long jobId = order.getJobPost().getId();
        companyRepository.findByIdWithLock(companyId);
        JobPost jobPost = jobPostRepository.findByIdWithLock(jobId).orElse(null);
        JobPostingOrder lockedOrder = orderRepository.findByIdWithLock(order.getId()).orElse(order);

        // 3. Kiểm tra số tiền
        String amountStr = params.get("vnp_Amount");
        long expectedAmountVnp = lockedOrder.getTotalAmount() * 100L;
        if (amountStr == null || !amountStr.matches("\\d+")) {
            lockedOrder.setReconciliationStatus("AMOUNT_MISMATCH");
            lockedOrder.setReconciliationNotes("vnp_Amount không hợp lệ: " + amountStr);
            orderRepository.save(lockedOrder);
            result.put("RspCode", "04");
            result.put("Message", "Invalid Amount");
            return ResponseEntity.ok(result);
        }

        long receivedAmount = Long.parseLong(amountStr);
        if (receivedAmount != expectedAmountVnp) {
            log.warn("JobPostingOrder IPN amount mismatch for order #{}: expected={}, received={}",
                    lockedOrder.getId(), expectedAmountVnp, receivedAmount);
            lockedOrder.setReconciliationStatus("AMOUNT_MISMATCH");
            lockedOrder.setVerifiedAmount(receivedAmount / 100L);
            lockedOrder.setReconciliationNotes("Số tiền nhận được (" + receivedAmount + ") không khớp (" + expectedAmountVnp + ")");
            orderRepository.save(lockedOrder);
            result.put("RspCode", "04");
            result.put("Message", "Invalid Amount");
            return ResponseEntity.ok(result);
        }

        // 4. Kiểm tra vnp_PayDate: regex 14 chữ số, cấm fallback now
        String payDateStr = params.get("vnp_PayDate");
        LocalDateTime parsedPayDate = null;
        if (payDateStr != null && payDateStr.matches("^\\d{14}$")) {
            try {
                parsedPayDate = LocalDateTime.parse(payDateStr, VNPAY_DATE_FMT);
            } catch (Exception e) {
                log.warn("Cannot parse vnp_PayDate: {}", payDateStr);
                lockedOrder.setReconciliationStatus("INVALID_PAY_DATE");
            }
        } else if (payDateStr != null && !payDateStr.isBlank()) {
            lockedOrder.setReconciliationStatus("INVALID_PAY_DATE");
            lockedOrder.setReconciliationNotes("vnp_PayDate không đúng định dạng 14 chữ số: " + payDateStr);
        }

        // 5. Kiểm tra duplicate transactionNo
        String transactionNo = params.get("vnp_TransactionNo");
        boolean isDuplicateTxn = false;
        if (transactionNo != null && !transactionNo.isBlank()) {
            if (orderRepository.existsByVnpTransactionNoAndIdNot(transactionNo, lockedOrder.getId())) {
                isDuplicateTxn = true;
                log.warn("Duplicate vnp_TransactionNo detected: {} for order #{}", transactionNo, lockedOrder.getId());
                lockedOrder.setReconciliationStatus("DUPLICATE_TRANSACTION");
                lockedOrder.setReconciliationNotes("Mã giao dịch " + transactionNo + " đã tồn tại ở đơn hàng khác");
                // Không gán transactionNo để tránh vi phạm unique index
            } else {
                lockedOrder.setVnpTransactionNo(transactionNo);
            }
        }

        // 6. Kiểm tra idempotency: Nếu đã thanh toán rồi
        if ("paid".equalsIgnoreCase(lockedOrder.getStatus())) {
            result.put("RspCode", "02");
            result.put("Message", "Order already confirmed");
            return ResponseEntity.ok(result);
        }

        String responseCode = params.get("vnp_ResponseCode");
        lockedOrder.setVnpBankCode(params.get("vnp_BankCode"));
        lockedOrder.setVnpPayDate(payDateStr);

        if ("00".equals(responseCode)) {
            lockedOrder.setVerifiedAmount(lockedOrder.getTotalAmount());

            // Trường hợp đơn đã bị hủy trước đó (quá 48h)
            if ("cancelled".equalsIgnoreCase(lockedOrder.getStatus())) {
                log.warn("IPN arrived for cancelled JobPostingOrder #{}. Marking PAID_AFTER_EXPIRED.", lockedOrder.getId());
                lockedOrder.setReconciliationStatus("PAID_AFTER_EXPIRED");
                lockedOrder.setReconciliationNotes("Thanh toán thành công nhưng đơn hàng đã bị hủy trước đó do quá hạn 48h. Cần Admin kích hoạt thủ công hoặc hoàn tiền.");
                lockedOrder.setPaidAt(parsedPayDate != null ? parsedPayDate : LocalDateTime.now());
                orderRepository.save(lockedOrder);
                result.put("RspCode", "00");
                result.put("Message", "Confirm Success (Paid After Expired)");
                return ResponseEntity.ok(result);
            }

            // Trường hợp phát hiện duplicate txn no
            if (isDuplicateTxn) {
                orderRepository.save(lockedOrder);
                result.put("RspCode", "00");
                result.put("Message", "Confirm Success (Duplicate Txn Logged)");
                return ResponseEntity.ok(result);
            }

            // Giao dịch bình thường hợp lệ
            lockedOrder.setStatus("paid");
            lockedOrder.setPaidAt(parsedPayDate != null ? parsedPayDate : LocalDateTime.now());
            lockedOrder.setDisplayStartAt(LocalDateTime.now());

            // Kích hoạt hiển thị cho JobPost
            if (jobPost != null) {
                int duration = lockedOrder.getDurationDays();
                LocalDateTime now = LocalDateTime.now();
                if ("RENEWAL".equalsIgnoreCase(lockedOrder.getOrderType())) {
                    if ("open".equalsIgnoreCase(jobPost.getStatus())
                            && jobPost.getPaidUntil() != null
                            && jobPost.getPaidUntil().isAfter(now)) {
                        jobPost.setPaidUntil(jobPost.getPaidUntil().plusDays(duration));
                    } else {
                        jobPost.setStatus("open");
                        jobPost.setPaidUntil(now.plusDays(duration));
                    }
                } else {
                    jobPost.setStatus("open");
                    jobPost.setPostingType("PAID");
                    jobPost.setModerationStatus("APPROVED");
                    jobPost.setPaidUntil(now.plusDays(duration));
                    if (jobPost.getPostedAt() == null) {
                        jobPost.setPostedAt(now);
                    }
                }

                // Tự động đồng bộ applicationDeadline với thời hạn hiển thị trả phí nếu deadline bị thiếu hoặc ngắn hơn
                LocalDate targetDeadline = jobPost.getPaidUntil() != null
                        ? jobPost.getPaidUntil().toLocalDate()
                        : now.plusDays(duration).toLocalDate();
                if (jobPost.getApplicationDeadline() == null || jobPost.getApplicationDeadline().isBefore(targetDeadline)) {
                    jobPost.setApplicationDeadline(targetDeadline);
                    log.info("JobPost #{} synced applicationDeadline to {}", jobPost.getId(), targetDeadline);
                }

                jobPostRepository.save(jobPost);
                log.info("JobPost #{} activated/extended until {}", jobPost.getId(), jobPost.getPaidUntil());
            }

            // Ghi nhận chi tiêu cho công ty
            try {
                companyService.recordCompanySpending(companyId, lockedOrder.getTotalAmount());
            } catch (Exception e) {
                log.error("Failed to record company spending for order #{}, company #{}: {}",
                        lockedOrder.getId(), companyId, e.getMessage());
            }

        } else {
            // Giao dịch không thành công
            lockedOrder.setStatus("failed");
            log.info("JobPostingOrder #{} payment failed with response code {}", lockedOrder.getId(), responseCode);
        }

        orderRepository.save(lockedOrder);
        result.put("RspCode", "00");
        result.put("Message", "Confirm Success");
        return ResponseEntity.ok(result);
    }

    /**
     * Admin kích hoạt thủ công cho các đơn đối soát (PAID_AFTER_EXPIRED, v.v.)
     * BẮT BUỘC: refund_status = NONE (Tuyệt đối không kích hoạt đơn đã hoàn tiền)
     */
    @Transactional
    public JobPostingOrderResponse manualActivateOrder(Long orderId, String reason, Integer durationDaysOverride, Account adminAccount) {
        JobPostingOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng #" + orderId));

        if (!"NONE".equalsIgnoreCase(order.getRefundStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tuyệt đối không thể kích hoạt đơn hàng đã hoàn tiền hoặc đang xử lý hoàn tiền (refund_status=" + order.getRefundStatus() + ")"
            );
        }

        // Khóa tuần tự Company -> JobPost -> Order
        Long companyId = order.getCompany().getId();
        Long jobId = order.getJobPost().getId();
        companyRepository.findByIdWithLock(companyId);
        JobPost jobPost = jobPostRepository.findByIdWithLock(jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng #" + jobId));
        JobPostingOrder lockedOrder = orderRepository.findByIdWithLock(order.getId()).orElse(order);

        int duration = (durationDaysOverride != null && durationDaysOverride >= 3)
                ? durationDaysOverride : lockedOrder.getDurationDays();

        LocalDateTime now = LocalDateTime.now();
        lockedOrder.setReconciliationStatus("RECONCILED_ACTIVATED");
        lockedOrder.setAdminActivatedBy(adminAccount);
        lockedOrder.setAdminActivatedAt(now);
        lockedOrder.setActivationReason(reason);
        lockedOrder.setDisplayStartAt(now);

        // Kích hoạt JobPost
        jobPost.setStatus("open");
        jobPost.setPostingType("PAID");
        jobPost.setModerationStatus("APPROVED");
        jobPost.setPaidUntil(now.plusDays(duration));
        if (jobPost.getPostedAt() == null) {
            jobPost.setPostedAt(now);
        }
        LocalDate targetDeadline = jobPost.getPaidUntil().toLocalDate();
        if (jobPost.getApplicationDeadline() == null || jobPost.getApplicationDeadline().isBefore(targetDeadline)) {
            jobPost.setApplicationDeadline(targetDeadline);
        }
        jobPostRepository.save(jobPost);
        JobPostingOrder saved = orderRepository.save(lockedOrder);

        // Ghi nhận chi tiêu cho công ty nếu chưa ghi nhận
        Long spendingAmount = (saved.getVerifiedAmount() != null && saved.getVerifiedAmount() > 0)
                ? saved.getVerifiedAmount()
                : saved.getTotalAmount();
        if (spendingAmount != null && spendingAmount > 0) {
            try {
                companyService.recordCompanySpending(companyId, spendingAmount);
            } catch (Exception e) {
                log.error("Failed to record company spending on manual activation for order #{}, company #{}: {}",
                        saved.getId(), companyId, e.getMessage());
            }
        }

        log.info("Admin #{} manually activated order #{} for JobPost #{} ({} days). Reason: {}",
                adminAccount.getId(), saved.getId(), jobId, duration, reason);

        return JobPostingOrderResponse.fromEntity(saved);
    }

    /**
     * Hủy tự động các đơn pending quá 48h chưa có thanh toán
     */
    @Transactional
    public int cancelExpiredPendingOrders() {
        LocalDateTime now = LocalDateTime.now();
        List<JobPostingOrder> expiredOrders = orderRepository
                .findByStatusAndPaymentDeadlineBeforeAndReconciliationStatusAndVnpTransactionNoIsNull("pending", now, "NONE");

        int count = 0;
        for (JobPostingOrder o : expiredOrders) {
            o.setStatus("cancelled");
            orderRepository.save(o);
            count++;
        }
        if (count > 0) {
            log.info("Cancelled {} expired pending job posting orders", count);
        }
        return count;
    }

    @Transactional(readOnly = true)
    public Page<JobPostingOrderResponse> getOrdersByCompany(Long companyId, Pageable pageable) {
        return orderRepository.findByCompany_IdOrderByCreatedAtDesc(companyId, pageable)
                .map(JobPostingOrderResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public Page<JobPostingOrderResponse> getReconciliationOrders(Pageable pageable) {
        return orderRepository.findByReconciliationStatusNotOrderByCreatedAtDesc("NONE", pageable)
                .map(JobPostingOrderResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public JobPostingOrderResponse getLatestOrderByJobId(Long jobId) {
        return orderRepository.findFirstByJobPost_IdOrderByCreatedAtDesc(jobId)
                .map(JobPostingOrderResponse::fromEntity)
                .orElse(null);
    }
}
