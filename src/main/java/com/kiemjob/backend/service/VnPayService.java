package com.kiemjob.backend.service;

import com.kiemjob.backend.config.VNPayConfig;
import com.kiemjob.backend.entity.FeaturedOrder;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.NotificationType;
import com.kiemjob.backend.entity.PaymentTransaction;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.FeaturedOrderRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.PaymentTransactionRepository;
import com.kiemjob.backend.security.CurrentUserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
public class VnPayService {

    private final VNPayConfig vnPayConfig;
    private final FeaturedOrderRepository orderRepository;
    private final PaymentTransactionRepository paymentRepository;
    private final JobPostRepository jobPostRepository;
    private final CompanyService companyService;
    private final NotificationService notificationService;
    private final CurrentUserService currentUserService;
    @Autowired(required = false)
    private org.springframework.cache.CacheManager cacheManager;

    @Autowired
    public VnPayService(
            VNPayConfig vnPayConfig,
            FeaturedOrderRepository orderRepository,
            PaymentTransactionRepository paymentRepository,
            JobPostRepository jobPostRepository,
            CompanyService companyService,
            NotificationService notificationService,
            CurrentUserService currentUserService
    ) {
        this.vnPayConfig = vnPayConfig;
        this.orderRepository = orderRepository;
        this.paymentRepository = paymentRepository;
        this.jobPostRepository = jobPostRepository;
        this.companyService = companyService;
        this.notificationService = notificationService;
        this.currentUserService = currentUserService;
    }

    public VnPayService(VNPayConfig vnPayConfig) {
        this(vnPayConfig, null, null, null, null, null, null);
    }

    public VnPayService() {
        this(null, null, null, null, null, null, null);
    }

    @Value("${vnpay.tmn-code:}")
    private String fallbackTmnCode;

    @Value("${vnpay.hash-secret:}")
    private String fallbackHashSecret;

    @Value("${vnpay.payment-url:}")
    private String fallbackPayUrl;

    @Value("${vnpay.return-url:}")
    private String fallbackReturnUrl;

    public static final ZoneId VNPAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int VNPAY_EXPIRE_MINUTES = 15;
    private static final DateTimeFormatter VNPAY_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private Clock vnpayClock = Clock.system(VNPAY_ZONE);

    void setVnpayClock(Clock clock) {
        this.vnpayClock = clock.withZone(VNPAY_ZONE);
    }

    private String requireConfig(String primary, String fallback, String envName) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        throw new IllegalStateException("Chưa cấu hình VNPay: thiếu biến môi trường " + envName);
    }

    public String getTmnCode() {
        return requireConfig(vnPayConfig != null ? vnPayConfig.getTmnCode() : null, fallbackTmnCode, "VNPAY_TMN_CODE");
    }

    public String getHashSecret() {
        return requireConfig(vnPayConfig != null ? vnPayConfig.getHashSecret() : null, fallbackHashSecret, "VNPAY_HASH_SECRET");
    }

    public String getPayUrl() {
        return requireConfig(vnPayConfig != null ? vnPayConfig.getPaymentUrl() : null, fallbackPayUrl, "VNPAY_PAYMENT_URL");
    }

    public String getReturnUrl() {
        return requireConfig(vnPayConfig != null ? vnPayConfig.getReturnUrl() : null, fallbackReturnUrl, "VNPAY_RETURN_URL");
    }

    /**
     * Tạo URL thanh toán VNPAY tuân thủ chuẩn VNPAY 2.1.0
     */
    public String createPaymentUrl(Long orderId, Long amount, String orderInfo, String ipAddress) {
        String txnRef = orderId + "_" + System.currentTimeMillis();
        String info = (orderInfo != null && !orderInfo.isBlank()) ? orderInfo : "Thanh toan don hang " + orderId;
        return createCustomPaymentUrl(txnRef, amount, info, ipAddress);
    }

    /**
     * Tạo URL thanh toán VNPAY với txnRef tùy biến (dùng cho JobPostingOrder, v.v.)
     */
    public String createCustomPaymentUrl(String txnRef, Long amount, String orderInfo, String ipAddress) {
        String clientIp = ipAddress;
        if (clientIp == null || clientIp.isBlank() || clientIp.contains(":") || "0:0:0:0:0:0:0:1".equals(clientIp)) {
            clientIp = "127.0.0.1";
        }

        String cleanOrderInfo = (orderInfo != null && !orderInfo.isBlank())
                ? orderInfo.replaceAll("[^a-zA-Z0-9\\s_-]", " ").trim().replaceAll("\\s+", " ")
                : "Thanh toan don hang " + txnRef;

        Map<String, String> vnpParams = new TreeMap<>();
        vnpParams.put("vnp_Version", "2.1.0");
        vnpParams.put("vnp_Command", "pay");
        vnpParams.put("vnp_TmnCode", getTmnCode());
        vnpParams.put("vnp_Amount", String.valueOf(amount * 100)); // VNPAY yêu cầu nhân 100
        vnpParams.put("vnp_CurrCode", "VND");
        vnpParams.put("vnp_TxnRef", txnRef);
        vnpParams.put("vnp_OrderInfo", cleanOrderInfo);
        vnpParams.put("vnp_OrderType", "other");
        vnpParams.put("vnp_Locale", "vn");
        vnpParams.put("vnp_ReturnUrl", getReturnUrl());
        vnpParams.put("vnp_IpAddr", clientIp);

        ZonedDateTime now = ZonedDateTime.now(vnpayClock);
        vnpParams.put("vnp_CreateDate", now.format(VNPAY_DATE_FMT));
        vnpParams.put("vnp_ExpireDate", now.plusMinutes(VNPAY_EXPIRE_MINUTES).format(VNPAY_DATE_FMT));

        StringBuilder hashData = new StringBuilder();
        StringBuilder query = new StringBuilder();

        Iterator<Map.Entry<String, String>> itr = vnpParams.entrySet().iterator();
        while (itr.hasNext()) {
            Map.Entry<String, String> entry = itr.next();
            String key = entry.getKey();
            String val = entry.getValue();
            if (val != null && !val.isEmpty()) {
                String encKey = URLEncoder.encode(key, StandardCharsets.US_ASCII);
                String encVal = URLEncoder.encode(val, StandardCharsets.US_ASCII);

                hashData.append(encKey).append('=').append(encVal);
                query.append(encKey).append('=').append(encVal);

                if (itr.hasNext()) {
                    hashData.append('&');
                    query.append('&');
                }
            }
        }

        String secureHash = hmacSHA512(getHashSecret(), hashData.toString());
        query.append("&vnp_SecureHash=").append(secureHash);

        return getPayUrl() + "?" + query.toString();
    }

    /**
     * Xác minh chữ ký từ VNPAY callback (IPN / Return URL)
     */
    public boolean verifySignature(Map<String, String> params) {
        String receivedHash = params.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isEmpty()) {
            return false;
        }

        Map<String, String> sortedParams = new TreeMap<>(params);
        sortedParams.remove("vnp_SecureHash");
        sortedParams.remove("vnp_SecureHashType");

        StringBuilder hashData = new StringBuilder();
        Iterator<Map.Entry<String, String>> iterator = sortedParams.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, String> entry = iterator.next();
            String key = entry.getKey();
            String val = entry.getValue();
            if (val != null && !val.isEmpty()) {
                String encKey = URLEncoder.encode(key, StandardCharsets.US_ASCII);
                String encVal = URLEncoder.encode(val, StandardCharsets.US_ASCII);

                hashData.append(encKey).append('=').append(encVal);
                if (iterator.hasNext()) {
                    hashData.append('&');
                }
            }
        }

        String expectedHash = hmacSHA512(getHashSecret(), hashData.toString());
        return expectedHash.equalsIgnoreCase(receivedHash);
    }

    /**
     * HMAC-SHA512
     */
    public String hmacSHA512(String key, String data) {
        try {
            Mac hmac512 = Mac.getInstance("HmacSHA512");
            SecretKeySpec secretKey = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512");
            hmac512.init(secretKey);
            byte[] result = hmac512.doFinal(data.getBytes(StandardCharsets.UTF_8));

            StringBuilder sb = new StringBuilder();
            for (byte b : result) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("Lỗi tạo chữ ký HMAC-SHA512", e);
        }
    }

    /**
     * Khởi tạo giao dịch thanh toán cho FeaturedOrder
     */
    @Transactional
    public Map<String, Object> createPaymentForFeaturedOrder(Long orderId, String clientIp) {
        FeaturedOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng #" + orderId));

        Recruiter recruiter = currentUserService.requireRecruiter();
        if (order.getRecruiter() == null || !order.getRecruiter().getId().equals(recruiter.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thanh toán đơn hàng này");
        }

        if (!"pending".equals(order.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Đơn hàng không ở trạng thái chờ thanh toán");
        }

        PaymentTransaction payment = paymentRepository
                .findAllByOrder_IdOrderByCreatedAtDesc(orderId)
                .stream()
                .filter(p -> "pending".equals(p.getStatus()) && "vnpay".equalsIgnoreCase(p.getProvider()))
                .findFirst()
                .orElseGet(() -> {
                    PaymentTransaction p = new PaymentTransaction();
                    p.setOrder(order);
                    p.setProvider("vnpay");
                    p.setProviderOrderRef("KJ-" + orderId + "-" + UUID.randomUUID().toString().substring(0, 8));
                    p.setProviderRequestId(UUID.randomUUID().toString());
                    p.setIdempotencyKey("vnpay_" + orderId + "_" + System.currentTimeMillis());
                    p.setRequestHash("orderId=" + orderId + "&provider=vnpay");
                    p.setAmount(order.getAmount());
                    p.setCurrency("VND");
                    p.setStatus("pending");
                    return paymentRepository.save(p);
                });

        String planName = order.getPlan() != null ? order.getPlan().getName() : "Goi noi bat";
        String orderInfo = "Thanh toan " + planName + " Don hang " + orderId;

        String paymentUrl = createPaymentUrl(orderId, order.getAmount(), orderInfo, clientIp);

        Map<String, Object> response = new HashMap<>();
        response.put("paymentUrl", paymentUrl);
        response.put("orderId", orderId);
        response.put("transactionId", payment.getId());
        response.put("amount", order.getAmount());
        response.put("provider", "vnpay");

        return response;
    }

    /**
     * Xử lý IPN từ VNPAY cho đơn hàng FeaturedOrder
     */
    @Transactional
    public ResponseEntity<Map<String, String>> processFeaturedOrderIpn(Map<String, String> params) {
        Map<String, String> result = new HashMap<>();
        String txnRef = params.get("vnp_TxnRef");
        String responseCode = params.get("vnp_ResponseCode");
        String transactionNo = params.get("vnp_TransactionNo");

        Long orderId = parseOrderIdFromTxnRef(txnRef);

        if (orderId == null) {
            result.put("RspCode", "01");
            result.put("Message", "Order not Found");
            return ResponseEntity.ok(result);
        }

        FeaturedOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            result.put("RspCode", "01");
            result.put("Message", "Order not Found");
            return ResponseEntity.ok(result);
        }

        // 1. Kiểm tra số tiền thanh toán (vnp_Amount đơn vị là VND * 100 theo chuẩn VNPAY)
        String amountStr = params.get("vnp_Amount");
        long expectedAmountVnp = (order.getAmount() != null ? order.getAmount() : 0L) * 100L;
        if (amountStr == null || !amountStr.matches("\\d+")) {
            result.put("RspCode", "04");
            result.put("Message", "Invalid Amount");
            return ResponseEntity.ok(result);
        }

        long receivedAmount = Long.parseLong(amountStr);
        if (receivedAmount != expectedAmountVnp) {
            log.warn("VNPAY IPN amount mismatch for order #{}: expected={}, received={}",
                    orderId, expectedAmountVnp, receivedAmount);
            result.put("RspCode", "04");
            result.put("Message", "Invalid Amount");
            return ResponseEntity.ok(result);
        }

        // 2. Tính Idempotency: Kiểm tra xem đơn hàng đã được xác nhận hoàn tất trước đó chưa
        if ("paid".equalsIgnoreCase(order.getStatus()) || "failed".equalsIgnoreCase(order.getStatus())) {
            result.put("RspCode", "02");
            result.put("Message", "Order already confirmed");
            return ResponseEntity.ok(result);
        }

        if ("00".equals(responseCode)) {
            updateOrderAndPaymentStatus(orderId, transactionNo, "paid", responseCode, "Thanh toán thành công qua VNPAY");
        } else {
            updateOrderAndPaymentStatus(orderId, transactionNo, "failed", responseCode, "Giao dịch thất bại");
        }

        result.put("RspCode", "00");
        result.put("Message", "Confirm Success");
        return ResponseEntity.ok(result);
    }

    public Long parseOrderIdFromTxnRef(String txnRef) {
        if (txnRef == null || txnRef.isBlank()) return null;
        try {
            if (txnRef.contains("_")) {
                return Long.parseLong(txnRef.split("_")[0]);
            }
            return Long.parseLong(txnRef);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void updateOrderAndPaymentStatus(Long orderId, String transactionNo, String status, String code, String message) {
        FeaturedOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null) return;

        LocalDateTime now = LocalDateTime.now();

        if ("paid".equals(status)) {
            boolean wasAlreadyPaid = "paid".equals(order.getStatus());
            order.setStatus("paid");
            order.setPaidAt(now);
            orderRepository.save(order);

            // Cập nhật total_spending và membership_tier cho doanh nghiệp nếu đơn hàng thanh toán thành công
            if (!wasAlreadyPaid && order.getAmount() != null && order.getAmount() > 0) {
                Long companyId = null;
                if (order.getJob() != null && order.getJob().getCompany() != null) {
                    companyId = order.getJob().getCompany().getId();
                } else if (order.getRecruiter() != null && order.getRecruiter().getCompanyId() != null) {
                    companyId = order.getRecruiter().getCompanyId();
                }

                if (companyId != null) {
                    try {
                        companyService.recordCompanySpending(companyId, order.getAmount());
                        log.info("Updated total spending (+{} VND) for company #{}", order.getAmount(), companyId);
                    } catch (Exception e) {
                        log.error("Failed to update company spending for order #{}, company #{}: {}", orderId, companyId, e.getMessage());
                    }
                }

                if (order.getRecruiter() != null && order.getRecruiter().getAccountId() != null) {
                    try {
                        String planName = order.getPlan() != null ? order.getPlan().getName() : "Gói dịch vụ";
                        notificationService.createNotification(
                                order.getRecruiter().getAccountId(),
                                "Thanh toán đơn hàng thành công",
                                "Đơn hàng #" + orderId + " (" + planName + ") đã được thanh toán thành công.",
                                NotificationType.PAYMENT,
                                order.getId()
                        );
                    } catch (Exception ex) {
                        log.warn("Không thể tạo thông báo thanh toán cho recruiter: {}", ex.getMessage());
                    }
                }
            }

            // Tự động kích hoạt trạng thái nổi bật cho tin tuyển dụng
            if (order.getJob() != null && order.getPlan() != null) {
                JobPost job = order.getJob();
                int durationDays = order.getPlan().getDurationDays() != null ? order.getPlan().getDurationDays() : 1;
                LocalDateTime currentUntil = job.getFeaturedUntil();
                LocalDateTime newUntil = (currentUntil != null && currentUntil.isAfter(now))
                        ? currentUntil.plusDays(durationDays)
                        : now.plusDays(durationDays);
                job.setIsFeatured(true);
                job.setFeaturedUntil(newUntil);
                job.setFeaturedReminderSent(false);
                jobPostRepository.save(job);
                if (cacheManager != null) {
                    var cache = cacheManager.getCache("featured_jobs");
                    if (cache != null) {
                        cache.clear();
                    }
                }
                log.info("Activated featured status for job #{} until {}", job.getId(), newUntil);
            }
        } else if ("failed".equals(status)) {
            order.setStatus("failed");
            orderRepository.save(order);
        }

        var payments = paymentRepository.findAllByOrder_IdOrderByCreatedAtDesc(orderId);
        if (!payments.isEmpty()) {
            PaymentTransaction payment = payments.get(0);
            if (transactionNo != null) {
                payment.setProviderTxnId(transactionNo);
            }
            if ("paid".equals(status) || "success".equals(status)) {
                payment.setStatus("success");
                payment.setCompletedAt(now);
            } else {
                payment.setStatus("failed");
                payment.setFailureCode(code);
                payment.setFailureMessage(message);
            }
            paymentRepository.save(payment);
        }
    }
}
