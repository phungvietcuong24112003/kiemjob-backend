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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JobPostingOrderServiceTest {

    @Mock
    private JobPostingOrderRepository orderRepository;

    @Mock
    private JobPostRepository jobPostRepository;

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private VnPayService vnPayService;

    @Mock
    private CompanyService companyService;

    @InjectMocks
    private JobPostingOrderService orderService;

    private Company company;
    private Recruiter recruiter;
    private JobPost paidJob;
    private Account adminAccount;

    @BeforeEach
    void setUp() {
        company = new Company();
        org.springframework.test.util.ReflectionTestUtils.setField(company, "id", 1L);
        company.setName("Công ty ABC");
        company.setTotalSpending(0L);

        recruiter = new Recruiter();
        org.springframework.test.util.ReflectionTestUtils.setField(recruiter, "id", 10L);
        recruiter.setCompanyId(1L);
        recruiter.setFullName("Nguyễn Văn Tuyển");

        paidJob = new JobPost();
        paidJob.setId(100L);
        paidJob.setCompany(company);
        paidJob.setPostedBy(recruiter);
        paidJob.setTitle("Senior Java Developer");
        paidJob.setPostingType("PAID");
        paidJob.setDurationDays(30);
        paidJob.setStatus("draft");
        paidJob.setModerationStatus("PENDING_REVIEW");

        adminAccount = new Account();
        adminAccount.setId(99L);
        adminAccount.setEmail("admin@kiemjob.com");
    }

    @Test
    @DisplayName("Tạo đơn hàng khi Admin duyệt tin PAID: Tính đúng số tiền (30 ngày * 1000 = 30000 VND), hạn 48h")
    void createOrderForApprovedPaidJob_success() {
        when(orderRepository.findFirstByJobPost_IdAndStatus(100L, "pending")).thenReturn(Optional.empty());
        when(orderRepository.save(any(JobPostingOrder.class))).thenAnswer(invocation -> {
            JobPostingOrder order = invocation.getArgument(0);
            order.setId(500L);
            return order;
        });

        JobPostingOrder order = orderService.createOrderForApprovedPaidJob(paidJob, adminAccount);

        assertNotNull(order);
        assertEquals(500L, order.getId());
        assertEquals("NEW_POST", order.getOrderType());
        assertEquals(30, order.getDurationDays());
        assertEquals(1000L, order.getPricePerDay());
        assertEquals(30000L, order.getTotalAmount());
        assertEquals("pending", order.getStatus());
        assertEquals("NONE", order.getReconciliationStatus());
        assertEquals("NONE", order.getRefundStatus());
        assertTrue(order.getVnpTxnRef().startsWith("JOBPOST_100_"));
        assertTrue(order.getPaymentDeadline().isAfter(LocalDateTime.now().plusHours(47)));
        verify(orderRepository).save(any(JobPostingOrder.class));
    }

    @Test
    @DisplayName("Tạo đơn gia hạn tin PAID: Thành công khi tin đang open")
    void createRenewalOrder_success() {
        paidJob.setStatus("open");
        paidJob.setPaidUntil(LocalDateTime.now().plusDays(5));

        when(jobPostRepository.findCompanyIdByJobId(100L)).thenReturn(Optional.of(1L));
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(jobPostRepository.findByIdWithLock(100L)).thenReturn(Optional.of(paidJob));
        when(orderRepository.findFirstByJobPost_IdAndStatus(100L, "pending")).thenReturn(Optional.empty());
        when(orderRepository.save(any(JobPostingOrder.class))).thenAnswer(invocation -> {
            JobPostingOrder order = invocation.getArgument(0);
            order.setId(600L);
            return order;
        });

        RenewalJobRequest request = new RenewalJobRequest();
        request.setDurationDays(15);

        JobPostingOrderResponse response = orderService.createRenewalOrder(100L, request, recruiter);

        assertNotNull(response);
        assertEquals("RENEWAL", response.getOrderType());
        assertEquals(15, response.getDurationDays());
        assertEquals(15000L, response.getTotalAmount());
        assertEquals("pending", response.getStatus());
    }

    @Test
    @DisplayName("IPN: Chữ ký không hợp lệ -> Trả về RspCode 97")
    void processIpn_invalidChecksum() {
        Map<String, String> params = Map.of("vnp_SecureHash", "fake_hash");
        when(vnPayService.verifySignature(params)).thenReturn(false);

        ResponseEntity<Map<String, String>> response = orderService.processIpn(params);

        assertEquals("97", response.getBody().get("RspCode"));
        assertEquals("Invalid Checksum", response.getBody().get("Message"));
    }

    @Test
    @DisplayName("IPN: Không tìm thấy đơn hàng -> Trả về RspCode 01")
    void processIpn_orderNotFound() {
        Map<String, String> params = Map.of("vnp_TxnRef", "JOBPOST_9999_123");
        when(vnPayService.verifySignature(params)).thenReturn(true);
        when(orderRepository.findByVnpTxnRef("JOBPOST_9999_123")).thenReturn(Optional.empty());

        ResponseEntity<Map<String, String>> response = orderService.processIpn(params);

        assertEquals("01", response.getBody().get("RspCode"));
    }

    @Test
    @DisplayName("IPN: Sai số tiền thanh toán -> Trả về RspCode 04 và ghi AMOUNT_MISMATCH")
    void processIpn_amountMismatch() {
        JobPostingOrder order = new JobPostingOrder();
        order.setId(500L);
        order.setCompany(company);
        order.setJobPost(paidJob);
        order.setTotalAmount(30000L);
        order.setStatus("pending");

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "JOBPOST_100_123");
        params.put("vnp_Amount", "2000000"); // 20.000 VND (thiếu)

        when(vnPayService.verifySignature(params)).thenReturn(true);
        when(orderRepository.findByVnpTxnRef("JOBPOST_100_123")).thenReturn(Optional.of(order));
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(jobPostRepository.findByIdWithLock(100L)).thenReturn(Optional.of(paidJob));
        when(orderRepository.findByIdWithLock(500L)).thenReturn(Optional.of(order));

        ResponseEntity<Map<String, String>> response = orderService.processIpn(params);

        assertEquals("04", response.getBody().get("RspCode"));
        assertEquals("AMOUNT_MISMATCH", order.getReconciliationStatus());
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("IPN: Thanh toán thành công -> Đơn thành paid, tin mở 'open', paidUntil được cập nhật, ghi spending")
    void processIpn_success() {
        JobPostingOrder order = new JobPostingOrder();
        order.setId(500L);
        order.setCompany(company);
        order.setJobPost(paidJob);
        order.setOrderType("NEW_POST");
        order.setDurationDays(30);
        order.setTotalAmount(30000L);
        order.setStatus("pending");

        String payDate = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "JOBPOST_100_123");
        params.put("vnp_Amount", "3000000"); // 30.000 * 100
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_TransactionNo", "14567890");
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_PayDate", payDate);

        when(vnPayService.verifySignature(params)).thenReturn(true);
        when(orderRepository.findByVnpTxnRef("JOBPOST_100_123")).thenReturn(Optional.of(order));
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(jobPostRepository.findByIdWithLock(100L)).thenReturn(Optional.of(paidJob));
        when(orderRepository.findByIdWithLock(500L)).thenReturn(Optional.of(order));
        when(orderRepository.existsByVnpTransactionNoAndIdNot("14567890", 500L)).thenReturn(false);

        ResponseEntity<Map<String, String>> response = orderService.processIpn(params);

        assertEquals("00", response.getBody().get("RspCode"));
        assertEquals("paid", order.getStatus());
        assertEquals("14567890", order.getVnpTransactionNo());
        assertEquals("open", paidJob.getStatus());
        assertNotNull(paidJob.getPaidUntil());
        verify(jobPostRepository).save(paidJob);
        verify(companyService).recordCompanySpending(1L, 30000L);
    }

    @Test
    @DisplayName("IPN đến muộn sau khi đơn bị hủy (quá 48h) -> Đặt PAID_AFTER_EXPIRED, KHÔNG tự động mở tin")
    void processIpn_paidAfterExpired() {
        JobPostingOrder order = new JobPostingOrder();
        order.setId(500L);
        order.setCompany(company);
        order.setJobPost(paidJob);
        order.setOrderType("NEW_POST");
        order.setDurationDays(30);
        order.setTotalAmount(30000L);
        order.setStatus("cancelled"); // Đã bị hủy trước đó

        String payDate = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "JOBPOST_100_123");
        params.put("vnp_Amount", "3000000");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_TransactionNo", "14567890");
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_PayDate", payDate);

        when(vnPayService.verifySignature(params)).thenReturn(true);
        when(orderRepository.findByVnpTxnRef("JOBPOST_100_123")).thenReturn(Optional.of(order));
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(jobPostRepository.findByIdWithLock(100L)).thenReturn(Optional.of(paidJob));
        when(orderRepository.findByIdWithLock(500L)).thenReturn(Optional.of(order));
        when(orderRepository.existsByVnpTransactionNoAndIdNot("14567890", 500L)).thenReturn(false);

        ResponseEntity<Map<String, String>> response = orderService.processIpn(params);

        assertEquals("00", response.getBody().get("RspCode"));
        assertEquals("PAID_AFTER_EXPIRED", order.getReconciliationStatus());
        assertEquals("cancelled", order.getStatus()); // Giữ nguyên cancelled
        assertEquals("draft", paidJob.getStatus()); // KHÔNG mở tin tự động
        verify(jobPostRepository, never()).save(paidJob);
    }

    @Test
    @DisplayName("Kích hoạt thủ công: Chặn tuyệt đối nếu đơn đã hoàn tiền (refund_status != NONE)")
    void manualActivateOrder_forbiddenIfRefunded() {
        JobPostingOrder order = new JobPostingOrder();
        order.setId(500L);
        order.setRefundStatus("REFUNDED");

        when(orderRepository.findById(500L)).thenReturn(Optional.of(order));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> orderService.manualActivateOrder(500L, "Duyệt đối soát", null, adminAccount)
        );

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Tuyệt đối không thể kích hoạt đơn hàng đã hoàn tiền"));
    }

    @Test
    @DisplayName("Kích hoạt thủ công: Thành công khi refund_status = NONE, chuyển sang RECONCILED_ACTIVATED")
    void manualActivateOrder_success() {
        JobPostingOrder order = new JobPostingOrder();
        order.setId(500L);
        order.setCompany(company);
        order.setJobPost(paidJob);
        order.setDurationDays(30);
        order.setReconciliationStatus("PAID_AFTER_EXPIRED");
        order.setRefundStatus("NONE");

        when(orderRepository.findById(500L)).thenReturn(Optional.of(order));
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(jobPostRepository.findByIdWithLock(100L)).thenReturn(Optional.of(paidJob));
        when(orderRepository.findByIdWithLock(500L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(JobPostingOrder.class))).thenAnswer(i -> i.getArgument(0));

        JobPostingOrderResponse response = orderService.manualActivateOrder(500L, "Xác minh ngân hàng hợp lệ", 30, adminAccount);

        assertNotNull(response);
        assertEquals("RECONCILED_ACTIVATED", order.getReconciliationStatus());
        assertEquals("open", paidJob.getStatus());
        assertNotNull(paidJob.getPaidUntil());
        verify(jobPostRepository).save(paidJob);
    }
}
