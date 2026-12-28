package com.kiemjob.backend.controller;

import com.kiemjob.backend.service.JobPostingOrderService;
import com.kiemjob.backend.service.VnPayService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class VnPayController {

    private final VnPayService vnPayService;
    private final JobPostingOrderService jobPostingOrderService;

    @Value("${app.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    /**
     * Tạo URL thanh toán VNPAY cho đơn hàng FeaturedOrder.
     * Hỗ trợ cả 2 endpoint: /api/vnpay/create-payment và /api/payments/vnpay/create-payment
     */
    @PostMapping({"/api/vnpay/create-payment", "/api/payments/vnpay/create-payment"})
    @PreAuthorize("hasRole('RECRUITER')")
    public ResponseEntity<Map<String, Object>> createPayment(
            @RequestBody Map<String, Object> body,
            HttpServletRequest request
    ) {
        if (!body.containsKey("orderId")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderId là bắt buộc");
        }

        Long orderId = Long.valueOf(body.get("orderId").toString());
        String clientIp = getClientIp(request);

        Map<String, Object> response = vnPayService.createPaymentForFeaturedOrder(orderId, clientIp);
        return ResponseEntity.ok(response);
    }

    /**
     * VNPAY Return URL - Người dùng được redirect về sau khi thanh toán.
     * Hỗ trợ cả 2 URL: /api/vnpay/return và /api/payments/vnpay/return
     *
     * Luồng xử lý:
     * 1. VNPay redirect trình duyệt về đây kèm tham số vnp_* (bao gồm chữ ký HMAC-SHA512).
     * 2. Backend xác thực chữ ký bằng hash-secret bí mật.
     * 3. Nếu hợp lệ VÀ responseCode == "00", Backend xử lý đơn hàng (cập nhật trạng thái paid,
     *    kích hoạt tin nổi bật/tin tuyển dụng) ngay tại đây. Logic xử lý đã có tính idempotent nên
     *    an toàn khi IPN cũng gọi lại song song.
     * 4. Redirect trình duyệt về Frontend kèm tham số &valid=true/false để hiển thị kết quả.
     */
    @GetMapping({"/api/vnpay/return", "/api/payments/vnpay/return"})
    public ResponseEntity<Void> vnpayReturn(HttpServletRequest request) {
        Map<String, String> params = extractVnPayParams(request);

        boolean isValid = vnPayService.verifySignature(params);

        String txnRef = params.get("vnp_TxnRef");
        String responseCode = params.get("vnp_ResponseCode");
        String transactionNo = params.get("vnp_TransactionNo");

        log.info("VNPAY Return: txnRef={}, responseCode={}, transactionNo={}, isValid={}",
                txnRef, responseCode, transactionNo, isValid);

        // Xử lý đơn hàng ngay tại Return URL nếu chữ ký hợp lệ.
        // Logic bên trong đã có kiểm tra idempotent (nếu đã paid thì bỏ qua),
        // nên an toàn khi IPN cũng xử lý song song trên production.
        if (isValid) {
            try {
                if (txnRef != null && txnRef.startsWith("JOBPOST_")) {
                    jobPostingOrderService.processIpn(params);
                } else {
                    vnPayService.processFeaturedOrderIpn(params);
                }
                log.info("Payment processed at Return URL for txnRef={}", txnRef);
            } catch (Exception e) {
                log.warn("Could not process payment at Return URL for txnRef={} (may already be processed via IPN): {}",
                        txnRef, e.getMessage());
            }
        }

        Long orderId = vnPayService.parseOrderIdFromTxnRef(txnRef);

        String baseFrontendUrl = frontendUrl != null ? frontendUrl.trim().replaceAll("/+$", "") : "";
        StringBuilder sb = new StringBuilder(baseFrontendUrl).append("/payment/result")
                .append("?vnp_ResponseCode=").append(responseCode != null ? responseCode : "99")
                .append("&vnp_TxnRef=").append(orderId != null ? orderId : (txnRef != null ? txnRef : ""))
                .append("&vnp_TransactionNo=").append(transactionNo != null ? transactionNo : "")
                .append("&valid=").append(isValid);

        if (txnRef != null && txnRef.startsWith("JOBPOST_")) {
            sb.append("&type=job_posting");
        }

        if (params.get("vnp_Amount") != null) {
            sb.append("&vnp_Amount=").append(params.get("vnp_Amount"));
        }
        if (params.get("vnp_BankCode") != null) {
            sb.append("&vnp_BankCode=").append(params.get("vnp_BankCode"));
        }
        if (params.get("vnp_PayDate") != null) {
            sb.append("&vnp_PayDate=").append(params.get("vnp_PayDate"));
        }
        if (params.get("vnp_OrderInfo") != null) {
            try {
                sb.append("&vnp_OrderInfo=").append(java.net.URLEncoder.encode(params.get("vnp_OrderInfo"), java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
        }
        if (params.get("vnp_CardType") != null) {
            sb.append("&vnp_CardType=").append(params.get("vnp_CardType"));
        }

        String targetUrl = sb.toString();

        return ResponseEntity.status(HttpStatus.FOUND)
                .header("Location", targetUrl)
                .build();
    }

    /**
     * VNPAY IPN (Instant Payment Notification) - Server-to-server callback.
     * Hỗ trợ cả 2 URL: /api/vnpay/ipn và /api/payments/vnpay/ipn
     */
    @GetMapping({"/api/vnpay/ipn", "/api/payments/vnpay/ipn"})
    public ResponseEntity<Map<String, String>> vnpayIpn(HttpServletRequest request) {
        Map<String, String> params = extractVnPayParams(request);

        boolean isValid = vnPayService.verifySignature(params);

        if (!isValid) {
            Map<String, String> result = new HashMap<>();
            result.put("RspCode", "97");
            result.put("Message", "Invalid Checksum");
            return ResponseEntity.ok(result);
        }

        String txnRef = params.get("vnp_TxnRef");
        if (txnRef != null && txnRef.startsWith("JOBPOST_")) {
            log.info("Routing VNPAY IPN to JobPostingOrderService for txnRef: {}", txnRef);
            return jobPostingOrderService.processIpn(params);
        }

        return vnPayService.processFeaturedOrderIpn(params);
    }

    private Map<String, String> extractVnPayParams(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        var paramNames = request.getParameterNames();
        while (paramNames.hasMoreElements()) {
            String name = paramNames.nextElement();
            String value = request.getParameter(name);
            if (value != null && !value.isEmpty()) {
                params.put(name, value);
            }
        }
        return params;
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
