package com.kiemjob.backend.service;

import com.kiemjob.backend.config.VNPayConfig;
import com.kiemjob.backend.entity.FeaturedOrder;
import com.kiemjob.backend.entity.PaymentTransaction;
import com.kiemjob.backend.repository.FeaturedOrderRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.PaymentTransactionRepository;
import com.kiemjob.backend.security.CurrentUserService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class VnPayServiceTest {

    @Test
    public void testHashMatchesNodeJsVnPayPackage() {
        String tmnCode = "09OJ9J27";
        String hashSecret = "NQA0XKHWWDP6OFJHN6H0TT4C8BGMEZNW";

        Map<String, String> vnpParams = new TreeMap<>();
        vnpParams.put("vnp_Version", "2.1.0");
        vnpParams.put("vnp_Command", "pay");
        vnpParams.put("vnp_TmnCode", tmnCode);
        vnpParams.put("vnp_Amount", "5000000");
        vnpParams.put("vnp_CurrCode", "VND");
        vnpParams.put("vnp_TxnRef", "123");
        vnpParams.put("vnp_OrderInfo", "Thanh toan don hang 123");
        vnpParams.put("vnp_OrderType", "other");
        vnpParams.put("vnp_Locale", "vn");
        vnpParams.put("vnp_ReturnUrl", "http://localhost:8080/api/vnpay/return");
        vnpParams.put("vnp_IpAddr", "127.0.0.1");
        vnpParams.put("vnp_CreateDate", "20261030223000");
        vnpParams.put("vnp_ExpireDate", "20261030224500");

        StringBuilder hashData = new StringBuilder();
        StringBuilder query = new StringBuilder();

        var itr = vnpParams.entrySet().iterator();
        while (itr.hasNext()) {
            var entry = itr.next();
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

        VNPayConfig config = new VNPayConfig();
        config.setTmnCode(tmnCode);
        config.setHashSecret(hashSecret);

        VnPayService service = new VnPayService(config);
        String calculatedHash = service.hmacSHA512(hashSecret, hashData.toString());

        String expectedHash = "c3909f5d298f6e03da84ef99b156fa34b9445e0e7698d49a771399d280e0aabad9b4a692d4e898ea5ce6e992d40e23d6688e10cb0cf590639e5c24b6a4b131bd";

        System.out.println("Calculated: " + calculatedHash);
        System.out.println("Expected:   " + expectedHash);
        assertEquals(expectedHash, calculatedHash);
    }

    @Test
    public void testCreateDateAndExpireDateUseAsiaHoChiMinhRegardlessOfSystemUtc() {
        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

            VNPayConfig config = createTestConfig();
            VnPayService service = new VnPayService(config);
            // 2026-11-29T17:50:00Z == 2026-11-30T00:50:00+07:00 (Asia/Ho_Chi_Minh)
            service.setVnpayClock(Clock.fixed(Instant.parse("2026-11-29T17:50:00Z"), ZoneOffset.UTC));

            String url = service.createCustomPaymentUrl("123_1700000000", 50000L, "Thanh toan don hang 123", "127.0.0.1");
            Map<String, String> params = parseQueryParams(url);

            assertEquals("20261130005000", params.get("vnp_CreateDate"));
            assertEquals("20261130010500", params.get("vnp_ExpireDate"));
            assertTrue(service.verifySignature(params));
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }

    @Test
    public void testVerifySignatureRejectsTamperedParams() {
        VNPayConfig config = createTestConfig();
        VnPayService service = new VnPayService(config);

        String url = service.createCustomPaymentUrl("123_1700000000", 50000L, "Thanh toan don hang 123", "127.0.0.1");
        Map<String, String> params = parseQueryParams(url);
        assertTrue(service.verifySignature(params));

        params.put("vnp_Amount", "100");
        assertFalse(service.verifySignature(params));
    }

    @Test
    public void testProcessFeaturedOrderIpnSuccessAndIdempotency() {
        VNPayConfig config = createTestConfig();
        FeaturedOrderRepository orderRepo = mock(FeaturedOrderRepository.class);
        PaymentTransactionRepository paymentRepo = mock(PaymentTransactionRepository.class);
        JobPostRepository jobPostRepo = mock(JobPostRepository.class);
        CompanyService companyService = mock(CompanyService.class);
        NotificationService notificationService = mock(NotificationService.class);
        CurrentUserService currentUserService = mock(CurrentUserService.class);

        VnPayService service = new VnPayService(
                config, orderRepo, paymentRepo, jobPostRepo, companyService, notificationService, currentUserService
        );

        FeaturedOrder order = new FeaturedOrder();
        order.setId(55L);
        order.setAmount(100000L);
        order.setStatus("pending");

        PaymentTransaction txn = new PaymentTransaction();
        txn.setId(99L);
        txn.setOrder(order);
        txn.setStatus("pending");

        when(orderRepo.findById(55L)).thenReturn(Optional.of(order));
        when(paymentRepo.findAllByOrder_IdOrderByCreatedAtDesc(55L)).thenReturn(List.of(txn));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "55_1700000000");
        params.put("vnp_Amount", "10000000");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_TransactionNo", "14567890");

        ResponseEntity<Map<String, String>> first = service.processFeaturedOrderIpn(params);
        assertEquals("00", first.getBody().get("RspCode"));
        assertEquals("paid", order.getStatus());
        assertEquals("success", txn.getStatus());
        assertEquals("14567890", txn.getProviderTxnId());

        ResponseEntity<Map<String, String>> duplicate = service.processFeaturedOrderIpn(params);
        assertEquals("02", duplicate.getBody().get("RspCode"));
        verify(orderRepo, times(1)).save(order);
    }

    @Test
    public void testProcessFeaturedOrderIpnFailedAndAmountMismatch() {
        VNPayConfig config = createTestConfig();
        FeaturedOrderRepository orderRepo = mock(FeaturedOrderRepository.class);
        PaymentTransactionRepository paymentRepo = mock(PaymentTransactionRepository.class);

        VnPayService service = new VnPayService(
                config, orderRepo, paymentRepo, mock(JobPostRepository.class),
                mock(CompanyService.class), mock(NotificationService.class), mock(CurrentUserService.class)
        );

        FeaturedOrder order = new FeaturedOrder();
        order.setId(56L);
        order.setAmount(100000L);
        order.setStatus("pending");

        PaymentTransaction txn = new PaymentTransaction();
        txn.setId(100L);
        txn.setOrder(order);
        txn.setStatus("pending");

        when(orderRepo.findById(56L)).thenReturn(Optional.of(order));
        when(paymentRepo.findAllByOrder_IdOrderByCreatedAtDesc(56L)).thenReturn(List.of(txn));

        Map<String, String> mismatchParams = new HashMap<>();
        mismatchParams.put("vnp_TxnRef", "56_1700000000");
        mismatchParams.put("vnp_Amount", "5000000");
        mismatchParams.put("vnp_ResponseCode", "00");

        ResponseEntity<Map<String, String>> mismatchResp = service.processFeaturedOrderIpn(mismatchParams);
        assertEquals("04", mismatchResp.getBody().get("RspCode"));
        assertEquals("pending", order.getStatus());

        Map<String, String> failParams = new HashMap<>();
        failParams.put("vnp_TxnRef", "56_1700000000");
        failParams.put("vnp_Amount", "10000000");
        failParams.put("vnp_ResponseCode", "24");
        failParams.put("vnp_TransactionNo", "14567891");

        ResponseEntity<Map<String, String>> failResp = service.processFeaturedOrderIpn(failParams);
        assertEquals("00", failResp.getBody().get("RspCode"));
        assertEquals("failed", order.getStatus());
        assertEquals("failed", txn.getStatus());
        assertEquals("24", txn.getFailureCode());
    }

    private VNPayConfig createTestConfig() {
        VNPayConfig config = new VNPayConfig();
        config.setTmnCode("09OJ9J27");
        config.setHashSecret("NQA0XKHWWDP6OFJHN6H0TT4C8BGMEZNW");
        config.setPaymentUrl("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html");
        config.setReturnUrl("https://d306ofuy9vurr5.cloudfront.net/api/payments/vnpay/return");
        return config;
    }

    private Map<String, String> parseQueryParams(String url) {
        Map<String, String> params = new TreeMap<>();
        String query = URI.create(url).getRawQuery();
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.US_ASCII);
            String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.US_ASCII);
            params.put(key, val);
        }
        return params;
    }
}
