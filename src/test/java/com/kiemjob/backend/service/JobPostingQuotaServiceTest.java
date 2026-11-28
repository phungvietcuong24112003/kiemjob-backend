package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.job.JobPostingQuotaResponse;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JobPostingQuotaServiceTest {

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private JobPostRepository jobPostRepository;

    @InjectMocks
    private JobPostingQuotaService quotaService;

    private Company testCompany;

    @BeforeEach
    void setUp() {
        testCompany = new Company();
        org.springframework.test.util.ReflectionTestUtils.setField(testCompany, "id", 1L);
        testCompany.setName("Công ty Test");
    }

    @Test
    @DisplayName("Lấy quota: Công ty luôn có hạn mức đăng tin (không giới hạn)")
    void getCompanyQuota_available() {
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(1L);

        JobPostingQuotaResponse response = quotaService.getCompanyQuota(1L);

        assertNotNull(response);
        assertEquals(1L, response.getUsedFreeJobs());
        assertEquals(999999L, response.getMaxFreeJobs());
        assertEquals(999999L, response.getRemainingFreeJobs());
        assertTrue(response.isFreeAvailable());
    }

    @Test
    @DisplayName("Lấy quota: Công ty có nhiều tin vẫn luôn sẵn sàng (không giới hạn)")
    void getCompanyQuota_exhausted() {
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(10L);

        JobPostingQuotaResponse response = quotaService.getCompanyQuota(1L);

        assertNotNull(response);
        assertEquals(10L, response.getUsedFreeJobs());
        assertTrue(response.isFreeAvailable());
    }

    @Test
    @DisplayName("Validate và Lock FREE Quota: Luôn thành công không giới hạn")
    void validateAndLockFreeQuota_success() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));

        Company result = quotaService.validateAndLockFreeQuota(1L);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        verify(companyRepository).findByIdWithLock(1L);
    }

    @Test
    @DisplayName("Validate cho Job cụ thể: Luôn thành công không giới hạn")
    void validateAndLockFreeQuotaForJob_success() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));

        assertDoesNotThrow(() -> quotaService.validateAndLockFreeQuotaForJob(1L, 100L));
    }
}
