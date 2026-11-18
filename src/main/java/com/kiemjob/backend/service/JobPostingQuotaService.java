package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.job.JobPostingQuotaResponse;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobPostingQuotaService {

    public static final long MAX_FREE_JOBS = 3L;
    public static final long PRICE_PER_DAY = 1000L;
    public static final int MIN_DURATION_DAYS = 3;
    public static final int MAX_DURATION_DAYS = 90;

    private final CompanyRepository companyRepository;
    private final JobPostRepository jobPostRepository;

    /**
     * Lấy thông tin hạn mức đăng tin miễn phí hiện tại của công ty
     */
    @Transactional(readOnly = true)
    public JobPostingQuotaResponse getCompanyQuota(Long companyId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        long used = jobPostRepository.countActiveFreeJobsByCompanyId(companyId);
        long remaining = Math.max(0, MAX_FREE_JOBS - used);
        boolean isAvailable = remaining > 0;

        return JobPostingQuotaResponse.builder()
                .usedFreeJobs(used)
                .maxFreeJobs(MAX_FREE_JOBS)
                .remainingFreeJobs(remaining)
                .isFreeAvailable(isAvailable)
                .pricePerDay(PRICE_PER_DAY)
                .minDurationDays(MIN_DURATION_DAYS)
                .maxDurationDays(MAX_DURATION_DAYS)
                .build();
    }

    /**
     * Khóa công ty và kiểm tra hạn mức tin FREE khi tạo mới hoặc gửi duyệt tin mới
     */
    @Transactional
    public Company validateAndLockFreeQuota(Long companyId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        Company company = companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công ty #" + companyId));

        long used = jobPostRepository.countActiveFreeJobsByCompanyId(companyId);
        if (used >= MAX_FREE_JOBS) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Công ty đã đạt giới hạn tối đa " + MAX_FREE_JOBS + " tin tuyển dụng miễn phí đang hoạt động hoặc chờ duyệt."
            );
        }
        return company;
    }

    /**
     * Khóa công ty và kiểm tra hạn mức tin FREE cho một tin cụ thể (dùng khi Admin duyệt hoặc Recruiter mở lại tin đã đóng)
     */
    @Transactional
    public Company validateAndLockFreeQuotaForJob(Long companyId, Long jobId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        Company company = companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công ty #" + companyId));

        long countOther = jobPostRepository.countOtherActiveFreeJobs(companyId, jobId);
        if (countOther >= MAX_FREE_JOBS) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Công ty đã có " + MAX_FREE_JOBS + " tin tuyển dụng miễn phí khác đang hoạt động hoặc chờ duyệt. Không thể kích hoạt thêm tin này."
            );
        }
        return company;
    }
}
