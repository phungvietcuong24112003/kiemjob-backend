package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.company.CompanyDeleteImpactResponse;
import com.kiemjob.backend.dto.company.CompanyRequest;
import com.kiemjob.backend.dto.company.CompanyResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.security.CurrentUserService;

import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class CompanyService {

    public static final String DELETED_COMPANY_FORBIDDEN_MSG =
            "Doanh nghiệp của bạn đã ngừng hoạt động hoặc bị xóa khỏi hệ thống. Bạn không thể thực hiện thao tác này.";

    private final CompanyRepository companyRepository;
    private final JobPostRepository jobPostRepository;
    private final CurrentUserService currentUserService;
    private final EntityManager entityManager;

    public CompanyService(CompanyRepository companyRepository) {
        this(companyRepository, null, null, null);
    }

    @Autowired
    public CompanyService(
            CompanyRepository companyRepository,
            JobPostRepository jobPostRepository,
            CurrentUserService currentUserService,
            EntityManager entityManager) {
        this.companyRepository = companyRepository;
        this.jobPostRepository = jobPostRepository;
        this.currentUserService = currentUserService;
        this.entityManager = entityManager;
    }

    // Tạo công ty: mặc định Bronze và luôn chờ duyệt
    @Transactional
    public CompanyResponse create(CompanyRequest request) {
        Company company = new Company();

        mapRequest(request, company);
        company.setStatus("pending");
        company.setMembershipTier("bronze");
        company.setTotalSpending(0L);

        return CompanyResponse.fromEntity(
            companyRepository.save(company)
        );
    }

    // Danh sách công ty đã duyệt
    @Transactional(readOnly = true)
    public Page<CompanyResponse> getApproved(int page, int size) {
        validatePagination(page, size);

        Pageable pageable = PageRequest.of(
            page,
            size,
            Sort.by(Sort.Direction.DESC, "id")
        );

        return companyRepository.findByStatus("approved", pageable)
            .map(CompanyResponse::fromEntity);
    }

    // Chi tiết công ty (ẩn công ty đã xóa đối với người dùng công khai)
    @Transactional(readOnly = true)
    public CompanyResponse getCompanyById(Long id) {
        Company company = findCompany(id);
        if (company.isDeleted() && !canViewDeletedCompany(id)) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy công ty"
            );
        }
        return CompanyResponse.fromEntity(company);
    }

    private boolean canViewDeletedCompany(Long companyId) {
        if (currentUserService == null) {
            return false;
        }
        if (currentUserService.isAdmin()) {
            return true;
        }
        return currentUserService.currentRecruiter()
                .map(r -> r.getCompanyId() != null && r.getCompanyId().equals(companyId))
                .orElse(false);
    }

    // Chi tiết: chỉ công khai công ty đã duyệt
    @Transactional(readOnly = true)
    public CompanyResponse getApprovedById(Long id) {
        Company company = findCompany(id);

        if (!"approved".equals(company.getStatus())) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy công ty"
            );
        }

        return CompanyResponse.fromEntity(company);
    }

    // Tìm kiếm chỉ trong các công ty đã duyệt
    @Transactional(readOnly = true)
    public List<CompanyResponse> searchApproved(String name) {
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Tên công ty tìm kiếm không được để trống"
            );
        }

        return companyRepository
            .findByStatusAndNameContainingIgnoreCase(
                "approved",
                name.trim(),
                Pageable.unpaged()
            )
            .getContent()
            .stream()
            .map(CompanyResponse::fromEntity)
            .toList();
    }

    // Admin xem danh sách chờ duyệt
    @Transactional(readOnly = true)
    public Page<CompanyResponse> getPending(int page, int size) {
        validatePagination(page, size);

        Pageable pageable = PageRequest.of(
            page,
            size,
            Sort.by(Sort.Direction.ASC, "id")
        );

        return companyRepository.findByStatus("pending", pageable)
            .map(CompanyResponse::fromEntity);
    }

    // Admin xem danh sách công ty với bộ lọc
    // Hỗ trợ: status, search, membershipTier
    @Transactional(readOnly = true)
    public Page<CompanyResponse> getAdminCompanies(
            String status,
            String search,
            String membershipTier,
            int page,
            int size) {

        validatePagination(page, size);

        Pageable pageable = PageRequest.of(
            page,
            size,
            Sort.by(Sort.Direction.DESC, "id")
        );

        String trimmedSearch =
            (search != null && !search.isBlank())
                ? search.trim() : null;

        String trimmedStatus =
            (status != null && !status.isBlank()
                && !"all".equalsIgnoreCase(status))
                ? status.trim().toLowerCase() : null;

        String trimmedTier =
            (membershipTier != null && !membershipTier.isBlank()
                && !"all".equalsIgnoreCase(membershipTier))
                ? membershipTier.trim().toLowerCase() : null;

        if (trimmedTier != null
                && !trimmedTier.equals("bronze")
                && !trimmedTier.equals("silver")
                && !trimmedTier.equals("gold")
                && !trimmedTier.equals("platinum")
                && !trimmedTier.equals("diamond")) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Hạng thành viên phải là bronze, silver, gold, platinum hoặc diamond"
            );
        }

        if (trimmedStatus != null && trimmedSearch != null
                && trimmedTier != null) {

            return companyRepository
                .findByStatusAndNameContainingIgnoreCaseAndMembershipTier(
                    trimmedStatus,
                    trimmedSearch,
                    trimmedTier,
                    pageable
                )
                .map(CompanyResponse::fromEntity);

        } else if (trimmedStatus != null && trimmedTier != null) {

            return companyRepository
                .findByStatusAndMembershipTier(
                    trimmedStatus,
                    trimmedTier,
                    pageable
                )
                .map(CompanyResponse::fromEntity);

        } else if (trimmedSearch != null && trimmedTier != null) {

            return companyRepository
                .findByNameContainingIgnoreCaseAndMembershipTier(
                    trimmedSearch,
                    trimmedTier,
                    pageable
                )
                .map(CompanyResponse::fromEntity);

        } else if (trimmedTier != null) {

            return companyRepository
                .findByMembershipTier(trimmedTier, pageable)
                .map(CompanyResponse::fromEntity);

        } else if (trimmedStatus != null && trimmedSearch != null) {

            return companyRepository
                .findByStatusAndNameContainingIgnoreCase(
                    trimmedStatus,
                    trimmedSearch,
                    pageable
                )
                .map(CompanyResponse::fromEntity);

        } else if (trimmedStatus != null) {

            return companyRepository.findByStatus(trimmedStatus, pageable)
                .map(CompanyResponse::fromEntity);

        } else if (trimmedSearch != null) {

            return companyRepository.findByNameContainingIgnoreCase(
                trimmedSearch,
                pageable
            ).map(CompanyResponse::fromEntity);

        } else {

            return companyRepository.findAll(pageable)
                .map(CompanyResponse::fromEntity);
        }
    }

    // Admin duyệt công ty
    @Transactional
    public CompanyResponse approve(Long id) {
        Company company = findCompany(id);
        if (company.isDeleted()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Không thể phê duyệt doanh nghiệp đã bị xóa"
            );
        }
        company.setStatus(Company.STATUS_APPROVED);

        return CompanyResponse.fromEntity(
            companyRepository.save(company)
        );
    }

    // Admin từ chối duyệt hoặc chuyển về chờ duyệt
    @Transactional
    public CompanyResponse reject(Long id) {
        Company company = findCompany(id);
        if (company.isDeleted()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Không thể chuyển trạng thái doanh nghiệp đã bị xóa"
            );
        }
        company.setStatus(Company.STATUS_PENDING);

        return CompanyResponse.fromEntity(
            companyRepository.save(company)
        );
    }

    // Cập nhật thông tin, không cho phép thay đổi status và hạng thành viên trực tiếp từ request này
    @Transactional
    public CompanyResponse update(Long id, CompanyRequest request) {
        Company company = findCompany(id);
        if (company.isDeleted()) {
            if (currentUserService != null && !currentUserService.isAdmin()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, DELETED_COMPANY_FORBIDDEN_MSG);
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể chỉnh sửa doanh nghiệp đã bị xóa");
        }

        mapRequest(request, company);

        return CompanyResponse.fromEntity(
            companyRepository.save(company)
        );
    }

    // Thống kê dữ liệu ảnh hưởng trước khi xóa mềm hoặc kiểm tra điều kiện xóa vĩnh viễn
    @Transactional(readOnly = true)
    public CompanyDeleteImpactResponse getDeleteImpact(Long id) {
        Company company = findCompany(id);
        return buildDeleteImpact(company);
    }

    // Xóa mềm công ty (mặc định): đánh dấu deleted, đóng toàn bộ tin tuyển dụng, bảo toàn dữ liệu lịch sử
    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public void delete(Long id) {
        Company company = companyRepository.findByIdWithLock(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy công ty với id: " + id
            ));

        if (company.isDeleted()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Doanh nghiệp này đã bị xóa trước đó"
            );
        }

        Long adminAccountId = currentUserService != null
            ? currentUserService.currentAccount().map(Account::getId).orElse(null)
            : null;

        company.setStatus(Company.STATUS_DELETED);
        company.setDeletedAt(LocalDateTime.now());
        company.setDeletedBy(adminAccountId);
        companyRepository.save(company);

        if (jobPostRepository != null) {
            jobPostRepository.closeActiveAndDraftJobsByCompanyId(id);
            jobPostRepository.clearFeaturedForCompanyJobs(id);
        }
    }

    // Xóa vĩnh viễn công ty có điều kiện: chỉ cho phép khi đã xóa mềm và không còn bất kỳ dữ liệu nghiệp vụ/tài chính cần bảo tồn
    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public void hardDelete(Long id) {
        Company company = companyRepository.findByIdWithLock(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy công ty với id: " + id
            ));

        if (!company.isDeleted()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Vui lòng xóa mềm doanh nghiệp trước khi thực hiện xóa vĩnh viễn"
            );
        }

        CompanyDeleteImpactResponse impact = buildDeleteImpact(company);
        if (!impact.isCanHardDelete()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Không thể xóa vĩnh viễn doanh nghiệp vì vẫn còn dữ liệu cần bảo tồn: "
                    + String.join("; ", impact.getHardDeleteBlockReasons())
            );
        }

        if (entityManager != null) {
            entityManager.createNativeQuery("DELETE FROM job_posts WHERE company_id = :companyId")
                .setParameter("companyId", id)
                .executeUpdate();

            entityManager.createNativeQuery("DELETE FROM recruiter WHERE companyid = :companyId")
                .setParameter("companyId", id)
                .executeUpdate();
        }

        companyRepository.delete(company);
        companyRepository.flush();
    }

    private CompanyDeleteImpactResponse buildDeleteImpact(Company company) {
        Long companyId = company.getId();
        long openJobs = countNative("SELECT COUNT(*) FROM job_posts WHERE company_id = :cid AND status = 'open'", companyId);
        long draftJobs = countNative("SELECT COUNT(*) FROM job_posts WHERE company_id = :cid AND status = 'draft'", companyId);
        long closedOrExpiredJobs = countNative("SELECT COUNT(*) FROM job_posts WHERE company_id = :cid AND status IN ('closed', 'expired')", companyId);
        long applications = countNative("""
            SELECT COUNT(*) FROM applications a
            JOIN job_posts jp ON jp.id = a.jobpost_id
            WHERE jp.company_id = :cid
            """, companyId);
        long interviews = countNative("""
            SELECT COUNT(*) FROM interviews i
            LEFT JOIN applications a ON a.id = i.application_id
            LEFT JOIN job_posts jp ON jp.id = a.jobpost_id
            LEFT JOIN recruiter r ON r.id = i.recruiter_id
            WHERE jp.company_id = :cid OR r.companyid = :cid
            """, companyId);
        long conversations = countNative("""
            SELECT COUNT(*) FROM conversations c
            JOIN recruiter r ON r.id = c.recruiter_id
            WHERE r.companyid = :cid
            """, companyId);
        long featuredOrders = countNative("""
            SELECT COUNT(*) FROM featured_orders fo
            LEFT JOIN recruiter r ON r.id = fo.recruiter_id
            LEFT JOIN job_posts jp ON jp.id = fo.job_id
            WHERE r.companyid = :cid OR jp.company_id = :cid
            """, companyId);
        long jobPostingOrders = countNative("""
            SELECT COUNT(*) FROM job_posting_orders jpo
            LEFT JOIN recruiter r ON r.id = jpo.recruiter_id
            LEFT JOIN job_posts jp ON jp.id = jpo.job_post_id
            WHERE jpo.company_id = :cid OR r.companyid = :cid OR jp.company_id = :cid
            """, companyId);
        long recruiters = countNative("SELECT COUNT(*) FROM recruiter WHERE companyid = :cid", companyId);

        List<String> reasons = new ArrayList<>();
        if (applications > 0) reasons.add(applications + " đơn ứng tuyển");
        if (interviews > 0) reasons.add(interviews + " lịch phỏng vấn");
        if (conversations > 0) reasons.add(conversations + " cuộc hội thoại");
        if (featuredOrders > 0) reasons.add(featuredOrders + " đơn quảng bá");
        if (jobPostingOrders > 0) reasons.add(jobPostingOrders + " đơn đăng tin / giao dịch VNPay");

        return CompanyDeleteImpactResponse.builder()
                .companyId(companyId)
                .companyName(company.getName())
                .status(company.getStatus())
                .openJobsCount(openJobs)
                .draftJobsCount(draftJobs)
                .closedOrExpiredJobsCount(closedOrExpiredJobs)
                .applicationsCount(applications)
                .interviewsCount(interviews)
                .conversationsCount(conversations)
                .featuredOrdersCount(featuredOrders)
                .jobPostingOrdersCount(jobPostingOrders)
                .recruitersCount(recruiters)
                .canHardDelete(reasons.isEmpty())
                .hardDeleteBlockReasons(reasons)
                .build();
    }

    private long countNative(String sql, Long companyId) {
        if (entityManager == null) {
            return 0L;
        }
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("cid", companyId)
                .getSingleResult();
        return result != null ? result.longValue() : 0L;
    }

    /**
     * Tích lũy số tiền thanh toán vào tổng chi tiêu (total_spending) của công ty
     * và tự động nâng hạng thành viên (membership_tier) theo định mức:
     * - Dưới 500.000: bronze
     * - 500.000+: silver
     * - 2.000.000+: gold
     * - 5.000.000+: platinum
     */
    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public Company recordCompanySpending(Long companyId, Long amount) {
        Company company = findCompany(companyId);
        company.addSpending(amount);
        return companyRepository.save(company);
    }

    public Company findCompany(Long id) {
        return companyRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy công ty với id: " + id
            ));
    }

    private void validatePagination(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "page phải >= 0 và size phải từ 1 đến 100"
            );
        }
    }

    private void mapRequest(
            CompanyRequest request,
            Company company) {

        company.setCompanyType(request.getCompanyType());
        company.setName(request.getName().trim());
        company.setLogoUrl(request.getLogoUrl());
        company.setBannerUrl(request.getBannerUrl());
        company.setEmail(request.getEmail());
        company.setPhone(request.getPhone());
        company.setDescription(request.getDescription());
    }
}
