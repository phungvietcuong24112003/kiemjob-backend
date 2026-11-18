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
    @DisplayName("Lấy quota: Công ty còn hạn mức FREE (used=1, remaining=2)")
    void getCompanyQuota_available() {
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(1L);

        JobPostingQuotaResponse response = quotaService.getCompanyQuota(1L);

        assertNotNull(response);
        assertEquals(1L, response.getUsedFreeJobs());
        assertEquals(3L, response.getMaxFreeJobs());
        assertEquals(2L, response.getRemainingFreeJobs());
        assertTrue(response.isFreeAvailable());
        assertEquals(1000L, response.getPricePerDay());
        assertEquals(3, response.getMinDurationDays());
        assertEquals(90, response.getMaxDurationDays());
    }

    @Test
    @DisplayName("Lấy quota: Công ty đã dùng hết hạn mức FREE (used=3, remaining=0)")
    void getCompanyQuota_exhausted() {
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(3L);

        JobPostingQuotaResponse response = quotaService.getCompanyQuota(1L);

        assertNotNull(response);
        assertEquals(3L, response.getUsedFreeJobs());
        assertEquals(0L, response.getRemainingFreeJobs());
        assertFalse(response.isFreeAvailable());
    }

    @Test
    @DisplayName("Validate và Lock FREE Quota: Thành công khi used < 3")
    void validateAndLockFreeQuota_success() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(2L);

        Company result = quotaService.validateAndLockFreeQuota(1L);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        verify(companyRepository).findByIdWithLock(1L);
        verify(jobPostRepository).countActiveFreeJobsByCompanyId(1L);
    }

    @Test
    @DisplayName("Validate và Lock FREE Quota: Ném lỗi 409 CONFLICT khi used >= 3")
    void validateAndLockFreeQuota_conflictWhenExhausted() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));
        when(jobPostRepository.countActiveFreeJobsByCompanyId(1L)).thenReturn(3L);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> quotaService.validateAndLockFreeQuota(1L)
        );

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertTrue(ex.getReason().contains("đạt giới hạn tối đa 3 tin"));
    }

    @Test
    @DisplayName("Validate cho Job cụ thể: Cho phép khi các tin khác < 3")
    void validateAndLockFreeQuotaForJob_success() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));
        when(jobPostRepository.countOtherActiveFreeJobs(1L, 100L)).thenReturn(2L);

        assertDoesNotThrow(() -> quotaService.validateAndLockFreeQuotaForJob(1L, 100L));
    }

    @Test
    @DisplayName("Validate cho Job cụ thể: Chặn 409 CONFLICT khi các tin khác đã đủ 3")
    void validateAndLockFreeQuotaForJob_conflict() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testCompany));
        when(jobPostRepository.countOtherActiveFreeJobs(1L, 100L)).thenReturn(3L);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> quotaService.validateAndLockFreeQuotaForJob(1L, 100L)
        );

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }
}
