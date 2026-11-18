package com.kiemjob.backend.controller;

import com.kiemjob.backend.service.JobPostingOrderService;
import com.kiemjob.backend.service.VnPayService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@RestController
@RequestMapping("/api/dev/vnpay")
@Profile({"dev", "test", "local"})
@RequiredArgsConstructor
public class DevPaymentTestController {

    private final JobPostingOrderService jobPostingOrderService;
    private final VnPayService vnPayService;

    /**
     * Giả lập callback IPN từ VNPay trong môi trường DEV/TEST
     */
    @PostMapping("/mock-jobpost-ipn")
    public ResponseEntity<Map<String, String>> mockJobPostIpn(
            @RequestParam String txnRef,
            @RequestParam Long amount,
            @RequestParam(defaultValue = "00") String responseCode,
            @RequestParam(required = false) String transactionNo
    ) {
        String payDate = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String txnNo = (transactionNo != null && !transactionNo.isBlank())
                ? transactionNo
                : String.valueOf(System.currentTimeMillis());

        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", vnPayService.getTmnCode());
        params.put("vnp_Amount", String.valueOf(amount * 100L));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_OrderInfo", "Thanh toan don hang " + txnRef);
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TransactionNo", txnNo);
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_PayDate", payDate);

        // Ký chữ ký số hợp lệ với HashSecret cấu hình
        StringBuilder hashData = new StringBuilder();
        var iterator = params.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            try {
                String encKey = java.net.URLEncoder.encode(entry.getKey(), java.nio.charset.StandardCharsets.US_ASCII);
                String encVal = java.net.URLEncoder.encode(entry.getValue(), java.nio.charset.StandardCharsets.US_ASCII);
                hashData.append(encKey).append('=').append(encVal);
                if (iterator.hasNext()) {
                    hashData.append('&');
                }
            } catch (Exception ignored) {}
        }
        String secureHash = vnPayService.hmacSHA512(vnPayService.getHashSecret(), hashData.toString());
        params.put("vnp_SecureHash", secureHash);

        log.info("Triggering mock IPN for txnRef={} with amount={}", txnRef, amount);
        return jobPostingOrderService.processIpn(params);
    }
}
