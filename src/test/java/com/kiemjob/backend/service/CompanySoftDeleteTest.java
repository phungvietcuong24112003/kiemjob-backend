package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.company.CompanyRequest;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.security.CurrentUserService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CompanySoftDeleteTest {

    @Mock
    private CompanyRepository companyRepository;
    @Mock
    private JobPostRepository jobPostRepository;
    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private EntityManager entityManager;

    private CompanyService companyService;

    private Company company;
    private Account adminAccount;

    @BeforeEach
    void setUp() {
        companyService = new CompanyService(
                companyRepository,
                jobPostRepository,
                currentUserService,
                entityManager
        );

        company = new Company();
        company.setName("Công ty Demo KiemJob");
        company.setCompanyType("big");
        company.setStatus(Company.STATUS_APPROVED);

        adminAccount = new Account();
        adminAccount.setId(99L);
        adminAccount.setEmail("admin@kiemjob.vn");
        adminAccount.setRole("admin");
    }

    @Test
    @DisplayName("Xóa mềm thành công: đặt status=deleted, deletedAt, deletedBy và đóng toàn bộ tin tuyển dụng")
    void softDelete_marksCompanyDeletedAndClosesJobs() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));
        when(currentUserService.currentAccount()).thenReturn(Optional.of(adminAccount));
        when(companyRepository.save(any(Company.class))).thenAnswer(inv -> inv.getArgument(0));

        companyService.delete(1L);

        assertEquals(Company.STATUS_DELETED, company.getStatus());
        assertNotNull(company.getDeletedAt());
        assertEquals(99L, company.getDeletedBy());
        assertTrue(company.isDeleted());

        verify(companyRepository).save(company);
        verify(jobPostRepository).closeActiveAndDraftJobsByCompanyId(1L);
        verify(jobPostRepository).clearFeaturedForCompanyJobs(1L);
        verify(companyRepository, never()).delete(any(Company.class));
    }

    @Test
    @DisplayName("Xóa mềm doanh nghiệp đã xóa trước đó -> trả về 409 Conflict")
    void softDelete_alreadyDeleted_throwsConflict() {
        company.setStatus(Company.STATUS_DELETED);
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> companyService.delete(1L)
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(jobPostRepository, never()).closeActiveAndDraftJobsByCompanyId(any());
    }

    @Test
    @DisplayName("Recruiter cố gắng cập nhật công ty đã bị xóa -> trả về 403 Forbidden")
    void updateDeletedCompany_asRecruiter_throwsForbidden() {
        company.setStatus(Company.STATUS_DELETED);
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(currentUserService.isAdmin()).thenReturn(false);

        CompanyRequest req = new CompanyRequest();
        req.setCompanyType("big");
        req.setName("Updated Name");

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> companyService.update(1L, req)
        );
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals(CompanyService.DELETED_COMPANY_FORBIDDEN_MSG, ex.getReason());
    }

    @Test
    @DisplayName("Xóa vĩnh viễn doanh nghiệp chưa xóa mềm -> bị từ chối 409 Conflict")
    void hardDelete_notSoftDeleted_throwsConflict() {
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> companyService.hardDelete(1L)
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    @DisplayName("Xóa vĩnh viễn doanh nghiệp còn đơn ứng tuyển / đơn hàng -> bị từ chối 409 Conflict")
    void hardDelete_withPreservableData_throwsConflict() {
        company.setStatus(Company.STATUS_DELETED);
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));

        Query mockQuery = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(mockQuery);
        when(mockQuery.setParameter(anyString(), any())).thenReturn(mockQuery);
        // Trả về 2 bản ghi cho mọi truy vấn đếm -> mô phỏng còn đơn ứng tuyển, hội thoại, đơn hàng
        when(mockQuery.getSingleResult()).thenReturn(2L);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> companyService.hardDelete(1L)
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertTrue(ex.getReason().contains("đơn ứng tuyển"));
        verify(companyRepository, never()).delete(any(Company.class));
    }

    @Test
    @DisplayName("Xóa vĩnh viễn doanh nghiệp sạch đã xóa mềm -> xóa thành công")
    void hardDelete_cleanCompany_succeeds() {
        company.setStatus(Company.STATUS_DELETED);
        when(companyRepository.findByIdWithLock(1L)).thenReturn(Optional.of(company));

        Query countQuery = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(countQuery);
        when(countQuery.setParameter(anyString(), any())).thenReturn(countQuery);
        when(countQuery.getSingleResult()).thenReturn(0L);
        when(countQuery.executeUpdate()).thenReturn(1);

        companyService.hardDelete(1L);

        verify(companyRepository).delete(company);
        verify(companyRepository).flush();
    }
}
