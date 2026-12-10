package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.job.JobPostRequest;
import com.kiemjob.backend.dto.job.JobPostResponse;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.JobsCategory;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobPostingOrderRepository;
import com.kiemjob.backend.repository.JobsCategoryRepository;
import com.kiemjob.backend.repository.RecruiterRepository;

import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.security.CurrentUserService;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.kiemjob.backend.dto.job.JobSpecializationResponse;
import com.kiemjob.backend.entity.JobPostSpecialization;
import com.kiemjob.backend.entity.JobSpecialization;
import com.kiemjob.backend.repository.JobPostSpecializationRepository;
import com.kiemjob.backend.repository.JobSpecializationRepository;

import com.kiemjob.backend.dto.job.JobAddressResponse;
import com.kiemjob.backend.entity.JobAddress;
import com.kiemjob.backend.repository.JobAddressRepository;
import com.kiemjob.backend.repository.JobModerationRepository;
import com.kiemjob.backend.dto.moderation.JobModerationResponse;
import com.kiemjob.backend.entity.JobModeration;
import com.kiemjob.backend.service.email.EmailService;
import com.kiemjob.backend.specification.JobPostSpecification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class JobPostService {

    private final JobPostRepository jobPostRepository;
    private final CompanyRepository companyRepository;
    private final JobsCategoryRepository jobsCategoryRepository;
    private final RecruiterRepository recruiterRepository;
    private final AccountRepository accountRepository;
    private final JobPostSpecializationRepository postSpecializationRepository;
    private final JobSpecializationRepository jobSpecializationRepository;
    private final JobAddressRepository jobAddressRepository;
    private final JobAddressService jobAddressService;
    private final JobModerationRepository jobModerationRepository;
    private final CurrentUserService currentUserService;
    private final EmailService emailService;
    private final JobPostingQuotaService jobPostingQuotaService;
    private final JobPostingOrderRepository jobPostingOrderRepository;
    private final JobPostingOrderService jobPostingOrderService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kiemjob.backend.service.search.JobSearchIndexService jobSearchIndexService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kiemjob.backend.repository.JobPostSearchRepository jobPostSearchRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kiemjob.backend.service.search.SearchTaxonomyService searchTaxonomyService;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private void reindexSearchDocSafely(Long jobPostId) {
        if (jobSearchIndexService != null && jobPostId != null) {
            jobSearchIndexService.reindexJobPost(jobPostId);
        }
    }

    public JobPostService(
            JobPostRepository jobPostRepository,
            CompanyRepository companyRepository,
            JobsCategoryRepository jobsCategoryRepository,
            RecruiterRepository recruiterRepository,
            AccountRepository accountRepository,
            JobPostSpecializationRepository postSpecializationRepository,
            JobSpecializationRepository jobSpecializationRepository,
            JobAddressRepository jobAddressRepository,
            JobAddressService jobAddressService,
            JobModerationRepository jobModerationRepository,
            CurrentUserService currentUserService,
            EmailService emailService,
            JobPostingQuotaService jobPostingQuotaService,
            JobPostingOrderRepository jobPostingOrderRepository,
            JobPostingOrderService jobPostingOrderService) {
        super();
        this.jobPostRepository = jobPostRepository;
        this.companyRepository = companyRepository;
        this.jobsCategoryRepository = jobsCategoryRepository;
        this.recruiterRepository = recruiterRepository;
        this.accountRepository = accountRepository;
        this.postSpecializationRepository = postSpecializationRepository;
        this.jobSpecializationRepository = jobSpecializationRepository;
        this.jobAddressRepository = jobAddressRepository;
        this.jobAddressService = jobAddressService;
        this.jobModerationRepository = jobModerationRepository;
        this.currentUserService = currentUserService;
        this.emailService = emailService;
        this.jobPostingQuotaService = jobPostingQuotaService;
        this.jobPostingOrderRepository = jobPostingOrderRepository;
        this.jobPostingOrderService = jobPostingOrderService;
    }

    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public JobPostResponse create(JobPostRequest request) {
        validateSalary(request.getSalaryMin(), request.getSalaryMax());

        JobsCategory category = jobsCategoryRepository
                .findById(request.getCategoryId())
                .orElseThrow(() -> notFound("Không tìm thấy danh mục"));

        Company company;
        Recruiter postedBy;

        if (currentUserService.isAdmin()) {
            if (request.getCompanyId() == null || request.getPostedById() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu ID công ty hoặc ID nhà tuyển dụng");
            }
            company = companyRepository.findById(request.getCompanyId())
                    .orElseThrow(() -> notFound("Không tìm thấy công ty"));
            postedBy = recruiterRepository.findById(request.getPostedById())
                    .orElseThrow(() -> notFound("Không tìm thấy nhà tuyển dụng"));
        } else {
            // Yêu cầu RECRUITER (lấy company/postedBy từ recruiter hiện tại)
            postedBy = currentUserService.requireRecruiter();
            company = companyRepository.findById(postedBy.getCompanyId())
                    .orElseThrow(() -> notFound("Không tìm thấy công ty của nhà tuyển dụng"));
        }

        if (company.isDeleted()) {
            if (currentUserService.isAdmin()) {
                throw conflict("Không thể tạo tin tuyển dụng cho doanh nghiệp đã bị xóa");
            }
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CompanyService.DELETED_COMPANY_FORBIDDEN_MSG);
        }

        JobPost jobPost = new JobPost();
        jobPost.setCompany(company);
        jobPost.setCategory(category);
        jobPost.setPostedBy(postedBy);

        applyRequest(jobPost, request);

        // Khi Nhà tuyển dụng tạo tin, bài luôn luôn ở trạng thái 'draft' (chờ admin duyệt)
        // Chỉ Quản trị viên (Admin) mới có quyền tạo trực tiếp bài ở trạng thái 'open'
        if (currentUserService.isAdmin()) {
            String targetStatus = request.getStatus();
            if (targetStatus == null || targetStatus.isBlank()) {
                targetStatus = "draft";
            }
            jobPost.setStatus(targetStatus);
            if ("open".equals(targetStatus)) {
                jobPost.setModerationStatus("APPROVED");
                jobPost.setPostedAt(LocalDateTime.now());
            } else {
                jobPost.setModerationStatus("DRAFT");
                jobPost.setPostedAt(null);
            }
        } else {
            jobPost.setStatus("draft");
            jobPost.setPostedAt(null);

            boolean submitForReview = !Boolean.FALSE.equals(request.getSubmitForReview());
            if (submitForReview) {
                jobPost.setModerationStatus("PENDING_REVIEW");
            } else {
                // Bản nháp chưa gửi duyệt
                jobPost.setModerationStatus("DRAFT");
            }
        }

        try {
            JobPost savedPost = jobPostRepository.saveAndFlush(jobPost);
            List<JobAddressResponse> addresses = List.of();
            if (request.getAddresses() != null && !request.getAddresses().isEmpty()) {
                addresses = jobAddressService.syncAddresses(savedPost.getId(), request.getAddresses());
            }
            reindexSearchDocSafely(savedPost.getId());
            return JobPostResponse.fromEntity(savedPost, addresses);
        } catch (DataIntegrityViolationException ex) {
            throw conflict("Dữ liệu tin tuyển dụng vi phạm ràng buộc");
        }
    }

    @Transactional(readOnly = true)
    public Page<JobPostResponse> getAll(
            String keyword,
            String status,
            Long companyId,
            Long categoryId,
            Long provinceId,
            BigDecimal salaryMin,
            BigDecimal salaryMax,
            String workingMode,
            List<Long> skillIds,
            Long specializationId,
            int page,
            int size,
            String sort) {
        validateStatusFilter(status);

        boolean isAdmin = currentUserService.isAdmin();
        var recruiterOpt = currentUserService.currentRecruiter();
        boolean isOwnerRecruiter = recruiterOpt.isPresent() && recruiterOpt.get().getCompanyId() != null
                && companyId != null && recruiterOpt.get().getCompanyId().equals(companyId);

        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));

        if (!isAdmin && !isOwnerRecruiter) {
            // Đối với ứng viên, khách vãng lai hoặc nhà tuyển dụng xem tin công khai:
            // Chỉ hiển thị bài viết đã được duyệt (status = 'open')
            if (status != null && !"open".equalsIgnoreCase(status)) {
                return Page.empty(pageable);
            }
        }

        Page<JobPost> postsPage;
        if (keyword != null && !keyword.isBlank()
                && jobPostSearchRepository != null
                && searchTaxonomyService != null) {
            var expansion = searchTaxonomyService.expandQuery(keyword);
            if (!expansion.foldedKeyword().isEmpty()) {
                String effectiveSort = (sort == null || sort.isBlank() || "newest".equalsIgnoreCase(sort))
                        ? "relevance"
                        : sort;
                Page<Long> idPage = jobPostSearchRepository.searchJobIds(
                        expansion,
                        status,
                        companyId,
                        categoryId,
                        provinceId,
                        salaryMin,
                        salaryMax,
                        workingMode,
                        skillIds,
                        specializationId,
                        isAdmin,
                        isOwnerRecruiter,
                        effectiveSort,
                        pageable
                );
                if (idPage.isEmpty()) {
                    return Page.empty(pageable);
                }
                List<Long> orderedIds = idPage.getContent();
                java.util.Map<Long, JobPost> byId = jobPostRepository.findByIdIn(orderedIds).stream()
                        .collect(java.util.stream.Collectors.toMap(JobPost::getId, p -> p));
                List<JobPost> orderedPosts = orderedIds.stream()
                        .map(byId::get)
                        .filter(java.util.Objects::nonNull)
                        .toList();
                postsPage = new PageImpl<>(orderedPosts, pageable, idPage.getTotalElements());
            } else {
                Specification<JobPost> spec = JobPostSpecification.filterJobs(
                        keyword, status, companyId, categoryId, provinceId,
                        salaryMin, salaryMax, workingMode, skillIds, specializationId,
                        isAdmin, isOwnerRecruiter, sort
                );
                postsPage = jobPostRepository.findAll(spec, pageable);
            }
        } else {
            Specification<JobPost> spec = JobPostSpecification.filterJobs(
                    keyword,
                    status,
                    companyId,
                    categoryId,
                    provinceId,
                    salaryMin,
                    salaryMax,
                    workingMode,
                    skillIds,
                    specializationId,
                    isAdmin,
                    isOwnerRecruiter,
                    sort
            );
            postsPage = jobPostRepository.findAll(spec, pageable);
        }
        if (postsPage.isEmpty()) {
            return Page.empty(pageable);
        }

        List<JobPost> posts = postsPage.getContent();
        List<Long> postIds = posts.stream().map(JobPost::getId).toList();

        List<JobAddress> allAddresses = jobAddressRepository.findByJobPost_IdIn(postIds);
        java.util.Map<Long, List<JobAddressResponse>> addressesByPostId = allAddresses.stream()
                .map(jobAddressService::toResponse)
                .collect(java.util.stream.Collectors.groupingBy(JobAddressResponse::getJobPostId));

        List<JobModeration> allModerations = jobModerationRepository.findByJobPost_IdInOrderByCreatedAtDescIdDesc(postIds);
        java.util.Map<Long, JobModerationResponse> latestModByPostId = new java.util.HashMap<>();
        for (JobModeration mod : allModerations) {
            if (mod.getJobPost() != null && !latestModByPostId.containsKey(mod.getJobPost().getId())) {
                latestModByPostId.put(mod.getJobPost().getId(), JobModerationResponse.fromEntity(mod));
            }
        }

        List<JobPostResponse> responses = posts.stream()
                .map(post -> {
                    JobPostResponse resp = JobPostResponse.fromEntity(
                            post,
                            addressesByPostId.getOrDefault(post.getId(), List.of()));
                    resp.setLatestModeration(latestModByPostId.get(post.getId()));
                    return resp;
                })
                .toList();

        return new PageImpl<>(responses, pageable, postsPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Page<JobPostResponse> getAll(
            String status,
            Long companyId,
            Long categoryId,
            Long provinceId) {
        return getAll(null, status, companyId, categoryId, provinceId, null, null, null, null, null, 0, 10, "newest");
    }

    @Cacheable(value = "featured_jobs", key = "#categoryId != null ? #categoryId : 'all'")
    @Transactional(readOnly = true)
    public List<JobPostResponse> getFeaturedJobs(Long categoryId) {
        List<JobPost> posts = jobPostRepository.findFeaturedJobs(categoryId);
        if (posts.isEmpty()) {
            return List.of();
        }

        List<Long> postIds = posts.stream().map(JobPost::getId).toList();
        List<JobAddress> allAddresses = jobAddressRepository.findByJobPost_IdIn(postIds);
        java.util.Map<Long, List<JobAddressResponse>> addressesByPostId = allAddresses.stream()
                .map(jobAddressService::toResponse)
                .collect(java.util.stream.Collectors.groupingBy(JobAddressResponse::getJobPostId));

        List<JobModeration> allModerations = jobModerationRepository.findByJobPost_IdInOrderByCreatedAtDescIdDesc(postIds);
        java.util.Map<Long, JobModerationResponse> latestModByPostId = new java.util.HashMap<>();
        for (JobModeration mod : allModerations) {
            if (mod.getJobPost() != null && !latestModByPostId.containsKey(mod.getJobPost().getId())) {
                latestModByPostId.put(mod.getJobPost().getId(), JobModerationResponse.fromEntity(mod));
            }
        }

        return posts.stream()
                .map(post -> {
                    JobPostResponse resp = JobPostResponse.fromEntity(
                            post,
                            addressesByPostId.getOrDefault(post.getId(), List.of()));
                    resp.setLatestModeration(latestModByPostId.get(post.getId()));
                    return resp;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public JobPostResponse getById(Long id) {
        JobPost jobPost = findJobPost(id);

        if (!"open".equalsIgnoreCase(jobPost.getStatus())
                || jobPost.getCompany() == null
                || !Company.STATUS_APPROVED.equalsIgnoreCase(jobPost.getCompany().getStatus())) {
            assertCanViewNonOpenJobPost(jobPost);
        }

        List<JobAddressResponse> addresses = jobAddressService.getByJobPostId(id);
        JobPostResponse response = JobPostResponse.fromEntity(jobPost, addresses);
        jobModerationRepository.findFirstByJobPost_IdOrderByCreatedAtDescIdDesc(id)
                .ifPresent(m -> response.setLatestModeration(JobModerationResponse.fromEntity(m)));
        return response;
    }

    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public JobPostResponse update(Long id, JobPostRequest request) {
        validateSalary(request.getSalaryMin(), request.getSalaryMax());

        JobPost jobPost = findJobPost(id);
        assertJobPostAccess(jobPost);

        Long companyId = jobPost.getCompany().getId();
        boolean isAdmin = currentUserService.isAdmin();

        JobsCategory category = jobsCategoryRepository
                .findById(request.getCategoryId())
                .orElseThrow(() -> notFound("Không tìm thấy danh mục"));

        jobPost.setCategory(category);
        applyRequest(jobPost, request);

        // Nhà tuyển dụng cập nhật tin không được tự ý kích hoạt 'open' (phải chờ admin duyệt lại)
        if (!isAdmin) {
            if ("closed".equalsIgnoreCase(request.getStatus())) {
                jobPost.setStatus("closed");
            } else {
                boolean submitForReview = !Boolean.FALSE.equals(request.getSubmitForReview());
                jobPost.setStatus("draft");
                jobPost.setPostedAt(null);
                if (submitForReview) {
                    jobPost.setModerationStatus("PENDING_REVIEW");
                } else {
                    jobPost.setModerationStatus("DRAFT");
                }
            }
        } else {
            if ("open".equals(jobPost.getStatus()) && jobPost.getPostedAt() == null) {
                jobPost.setPostedAt(LocalDateTime.now());
            }
        }

        try {
            JobPost savedPost = jobPostRepository.saveAndFlush(jobPost);
            if (request.getAddresses() != null) {
                jobAddressService.syncAddresses(savedPost.getId(), request.getAddresses());
            }
            reindexSearchDocSafely(savedPost.getId());
            List<JobAddressResponse> addresses = jobAddressService.getByJobPostId(savedPost.getId());
            JobPostResponse response = JobPostResponse.fromEntity(savedPost, addresses);
            jobModerationRepository.findFirstByJobPost_IdOrderByCreatedAtDescIdDesc(savedPost.getId())
                    .ifPresent(m -> response.setLatestModeration(JobModerationResponse.fromEntity(m)));
            return response;
        } catch (DataIntegrityViolationException ex) {
            throw conflict("Dữ liệu tin tuyển dụng vi phạm ràng buộc");
        }
    }

    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public void delete(Long id) {
        JobPost jobPost = findJobPost(id);
        assertJobPostAccess(jobPost);

        if (jobPostingOrderRepository.existsByJobPost_Id(id)) {
            throw conflict("Không thể xóa vĩnh viễn tin tuyển dụng này vì đã có dữ liệu đơn hàng và đối soát tài chính. Vui lòng chọn đóng tin.");
        }

        try {
            if (entityManager != null) {
                entityManager.createNativeQuery(
                                "DELETE FROM interviews WHERE application_id IN (SELECT id FROM applications WHERE jobpost_id = :jobId)")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("DELETE FROM applications WHERE jobpost_id = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("DELETE FROM saved_jobs WHERE jobid = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("DELETE FROM job_details WHERE jobid = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("DELETE FROM job_skills WHERE jobid = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("DELETE FROM job_moderations WHERE job_id = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
                entityManager.createNativeQuery("UPDATE featured_orders SET job_id = NULL WHERE job_id = :jobId")
                        .setParameter("jobId", id)
                        .executeUpdate();
            }
            if (jobSearchIndexService != null) {
                jobSearchIndexService.deleteByJobPostId(id);
            }
            jobAddressRepository.deleteByJobPost_Id(id);
            postSpecializationRepository.deleteByJobPost_Id(id);
            jobPostRepository.delete(jobPost);
            jobPostRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw conflict(
                    "Không thể xóa tin tuyển dụng vì đang có dữ liệu liên quan");
        }
    }

    @Transactional
    public JobPostResponse updateStatus(Long id, String status) {
        return updateStatus(id, status, null);
    }

    @CacheEvict(value = "featured_jobs", allEntries = true)
    @Transactional
    public JobPostResponse updateStatus(Long id, String status, String reason) {
        validateStatusFilter(status);

        Long companyId = jobPostRepository.findCompanyIdByJobId(id)
                .orElseThrow(() -> notFound("Không tìm thấy tin tuyển dụng có ID: " + id));

        boolean isAdmin = currentUserService.isAdmin();

        // 1. Khóa Company trước
        Company company = companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> notFound("Không tìm thấy công ty có ID: " + companyId));
        if (company.isDeleted() && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CompanyService.DELETED_COMPANY_FORBIDDEN_MSG);
        }

        // 2. Khóa JobPost sau
        JobPost jobPost = jobPostRepository.findByIdWithLock(id)
                .orElseThrow(() -> notFound("Không tìm thấy tin tuyển dụng có ID: " + id));

        assertJobPostAccess(jobPost);

        Account adminAccount = currentUserService.currentAccount().orElse(null);

        // Nhà tuyển dụng thao tác chuyển trạng thái
        if (!isAdmin) {
            if ("closed".equalsIgnoreCase(status)) {
                // Đóng tin -> giải phóng quota nếu là FREE
                jobPost.setStatus("closed");
            } else if ("open".equalsIgnoreCase(status)) {
                // Mở lại tin đã đóng
                if (!"closed".equalsIgnoreCase(jobPost.getStatus())) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Chỉ Quản trị viên mới có quyền phê duyệt công khai tin tuyển dụng"
                    );
                }

                jobPost.setStatus("open");
            } else {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không thể chuyển trạng thái tùy ý");
            }
        } else {
            // Quản trị viên thao tác
            if ("open".equalsIgnoreCase(status)) {
                jobPost.setStatus("open");
                jobPost.setModerationStatus("APPROVED");
                if (jobPost.getPostedAt() == null) {
                    jobPost.setPostedAt(LocalDateTime.now());
                }

                saveJobModerationRecord(jobPost, adminAccount, "approved", reason);
                sendModerationEmail(jobPost, "approved", reason);

            } else if ("closed".equalsIgnoreCase(status)) {
                jobPost.setStatus("closed");
                jobPost.setModerationStatus("REJECTED");
                jobPost.setRejectionReason(reason);

                saveJobModerationRecord(jobPost, adminAccount, "rejected", reason);
                sendModerationEmail(jobPost, "rejected", reason);
            } else {
                jobPost.setStatus(status);
            }
        }

        JobPost savedPost = jobPostRepository.saveAndFlush(jobPost);
        reindexSearchDocSafely(savedPost.getId());
        List<JobAddressResponse> addresses = jobAddressService.getByJobPostId(savedPost.getId());
        JobPostResponse response = JobPostResponse.fromEntity(savedPost, addresses);
        jobModerationRepository.findFirstByJobPost_IdOrderByCreatedAtDescIdDesc(savedPost.getId())
                .ifPresent(m -> response.setLatestModeration(JobModerationResponse.fromEntity(m)));
        return response;
    }

    @Transactional
    public JobPostResponse adminModerateJob(Long id, com.kiemjob.backend.dto.job.AdminModerateJobRequest request) {
        if (!currentUserService.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ Quản trị viên mới có quyền kiểm duyệt tin");
        }
        String status = "APPROVED".equalsIgnoreCase(request.getDecision()) ? "open" : "closed";
        return updateStatus(id, status, request.getReason());
    }

    private void saveJobModerationRecord(JobPost jobPost, Account adminAccount, String status, String note) {
        jobModerationRepository.findFirstByJobPost_IdOrderByCreatedAtDescIdDesc(jobPost.getId())
                .ifPresentOrElse(
                        mod -> {
                            mod.setModerationStatus(status);
                            mod.setReviewedBy(adminAccount);
                            mod.setReviewedAt(LocalDateTime.now());
                            jobModerationRepository.save(mod);
                        },
                        () -> {
                            JobModeration newMod = new JobModeration();
                            newMod.setJobPost(jobPost);
                            newMod.setModerationStatus(status);
                            newMod.setReviewedBy(adminAccount);
                            newMod.setReviewedAt(LocalDateTime.now());
                            newMod.setResult(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                                    .put("note", note != null ? note : ("Kiểm duyệt bởi Quản trị viên: " + status)));
                            jobModerationRepository.save(newMod);
                        }
                );
    }

    private void sendModerationEmail(JobPost jobPost, String decision, String reason) {
        if (jobPost == null || jobPost.getPostedBy() == null) {
            return;
        }
        Recruiter recruiter = jobPost.getPostedBy();
        String recipientEmail = null;
        if (recruiter.getAccountId() != null) {
            recipientEmail = accountRepository.findById(recruiter.getAccountId())
                    .map(Account::getEmail)
                    .orElse(null);
        }

        if (recipientEmail != null && !recipientEmail.isBlank()) {
            String companyName = jobPost.getCompany() != null ? jobPost.getCompany().getName() : "";
            emailService.sendJobModerationResult(
                    recipientEmail,
                    recruiter.getFullName(),
                    jobPost.getTitle(),
                    companyName,
                    decision,
                    reason
            );
        }
    }

    public void assertJobPostAccess(JobPost jobPost) {
        if (currentUserService.isAdmin()) {
            return;
        }

        Recruiter recruiter = currentUserService.requireRecruiter();
        if (jobPost == null || jobPost.getCompany() == null || recruiter.getCompanyId() == null
                || !jobPost.getCompany().getId().equals(recruiter.getCompanyId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bạn không có quyền quản lý tin tuyển dụng này"
            );
        }
        if (jobPost.getCompany().isDeleted()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    CompanyService.DELETED_COMPANY_FORBIDDEN_MSG
            );
        }
    }

    private void assertCanViewNonOpenJobPost(JobPost jobPost) {
        if (currentUserService.isAdmin()) {
            return;
        }

        var recruiterOpt = currentUserService.currentRecruiter();
        if (recruiterOpt.isPresent()) {
            Recruiter currentRecruiter = recruiterOpt.get();
            if (currentRecruiter.getCompanyId() != null
                    && jobPost.getCompany() != null
                    && currentRecruiter.getCompanyId().equals(jobPost.getCompany().getId())) {
                return;
            }
        }

        throw notFound("Không tìm thấy tin tuyển dụng hoặc tin chưa được công khai");
    }

    private void applyRequest(JobPost jobPost, JobPostRequest request) {
        jobPost.setStatus(
                request.getStatus() == null ? "draft" : request.getStatus());
        jobPost.setTitle(request.getTitle().trim());
        jobPost.setEducationalRequirement(
                normalize(request.getEducationalRequirement()));

        if (request.getApplicationDeadline() != null) {
            if (request.getApplicationDeadline().isBefore(LocalDate.now())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Hạn chót nộp hồ sơ (" + request.getApplicationDeadline() + ") không được ở trong quá khứ hoặc trước ngày hôm nay (" + LocalDate.now() + ")"
                );
            }
            if (!request.getApplicationDeadline().equals(jobPost.getApplicationDeadline())) {
                jobPost.setExpirationReminderSent(false);
            }
        }
        jobPost.setApplicationDeadline(request.getApplicationDeadline());
        jobPost.setVacancies(request.getVacancies());
        jobPost.setWorkingMode(request.getWorkingMode());
        jobPost.setSalaryMin(request.getSalaryMin());
        jobPost.setSalaryMax(request.getSalaryMax());

        // Bảo toàn dữ liệu khi PUT không gửi trường requiredSkills (null)
        if (request.getRequiredSkills() != null) {
            jobPost.setRequiredSkills(normalizeRequiredSkills(request.getRequiredSkills()));
        } else if (jobPost.getRequiredSkills() == null) {
            jobPost.setRequiredSkills(new java.util.ArrayList<>());
        }

        if (request.getApplicationDeadline() == null && request.getDurationDays() != null && request.getDurationDays() >= 3) {
            jobPost.setApplicationDeadline(LocalDate.now().plusDays(request.getDurationDays()));
        }
        jobPost.setPostingType("FREE");
        jobPost.setDurationDays(null);
    }

    private List<String> normalizeRequiredSkills(List<String> rawSkills) {
        if (rawSkills == null || rawSkills.isEmpty()) {
            return new java.util.ArrayList<>();
        }
        java.util.Set<String> seenLower = new java.util.HashSet<>();
        List<String> result = new java.util.ArrayList<>();
        for (String raw : rawSkills) {
            if (raw == null) continue;
            String cleaned = raw.trim().replaceAll("\\s+", " ");
            if (cleaned.isEmpty()) continue;
            String key = cleaned.toLowerCase(java.util.Locale.ROOT);
            if (seenLower.add(key)) {
                result.add(cleaned);
                if (result.size() >= 15) {
                    break;
                }
            }
        }
        return result;
    }

    private void validateSalary(BigDecimal min, BigDecimal max) {
        if (min != null && min.signum() < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Lương tối thiểu không được âm");
        }

        if (max != null && max.signum() < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Lương tối đa không được âm");
        }

        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Lương tối thiểu không được lớn hơn lương tối đa");
        }
    }

    private void validateStatusFilter(String status) {
        if (status != null
                && !List.of("draft", "open", "closed", "expired")
                        .contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Trạng thái không hợp lệ");
        }
    }

    public JobPost findJobPost(Long id) {
        return jobPostRepository.findById(id)
                .orElseThrow(() -> notFound(
                        "Không tìm thấy tin tuyển dụng có ID: " + id));
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    @Transactional(readOnly = true)
    public List<JobSpecializationResponse> getSpecializationsByJobPostId(Long jobPostId) {
        return postSpecializationRepository
                .findByJobPost_IdOrderBySpecialization_NameAsc(jobPostId)
                .stream()
                .map(jps -> {
                    JobSpecialization s = jps.getSpecialization();
                    return JobSpecializationResponse.builder()
                            .id(s.getId())
                            .jobCategoryId(s.getJobCategory().getId())
                            .jobCategoryName(s.getJobCategory().getName())
                            .name(s.getName())
                            .build();
                })
                .toList();
    }

    @Transactional
    public List<JobSpecializationResponse> updateJobPostSpecializations(
            Long jobPostId,
            List<Long> specializationIds
    ) {
        JobPost jobPost = findJobPost(jobPostId);
        assertJobPostAccess(jobPost);

        postSpecializationRepository.deleteByJobPost_Id(jobPostId);

        if (specializationIds != null && !specializationIds.isEmpty()) {
            for (Long specId : specializationIds) {
                if (specId == null) continue;
                JobSpecialization spec = jobSpecializationRepository.findById(specId)
                        .orElseThrow(() -> notFound("Không tìm thấy chuyên môn ID: " + specId));

                JobPostSpecialization jps = JobPostSpecialization.builder()
                        .jobPost(jobPost)
                        .specialization(spec)
                        .build();
                postSpecializationRepository.save(jps);
            }
        }

        reindexSearchDocSafely(jobPostId);
        return getSpecializationsByJobPostId(jobPostId);
    }

    @Transactional(readOnly = true)
    public List<JobAddressResponse> getAddressesByJobPostId(Long jobPostId) {
        return jobAddressService.getByJobPostId(jobPostId);
    }

    @Transactional
    public List<JobAddressResponse> updateJobPostAddresses(
            Long jobPostId,
            List<com.kiemjob.backend.dto.job.JobAddressRequest> requests
    ) {
        JobPost jobPost = findJobPost(jobPostId);
        assertJobPostAccess(jobPost);
        return jobAddressService.syncAddresses(jobPostId, requests);
    }
}
