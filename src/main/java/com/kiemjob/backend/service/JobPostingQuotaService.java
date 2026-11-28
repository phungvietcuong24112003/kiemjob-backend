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

    public static final long MAX_FREE_JOBS = 999999L;
    public static final long PRICE_PER_DAY = 0L;
    public static final int MIN_DURATION_DAYS = 3;
    public static final int MAX_DURATION_DAYS = 365;

    private final CompanyRepository companyRepository;
    private final JobPostRepository jobPostRepository;

    /**
     * Lấy thông tin hạn mức đăng tin hiện tại của công ty (Không giới hạn số lượng tin miễn phí)
     */
    @Transactional(readOnly = true)
    public JobPostingQuotaResponse getCompanyQuota(Long companyId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        long used = jobPostRepository.countActiveFreeJobsByCompanyId(companyId);

        return JobPostingQuotaResponse.builder()
                .usedFreeJobs(used)
                .maxFreeJobs(MAX_FREE_JOBS)
                .remainingFreeJobs(MAX_FREE_JOBS)
                .isFreeAvailable(true)
                .pricePerDay(0L)
                .minDurationDays(MIN_DURATION_DAYS)
                .maxDurationDays(MAX_DURATION_DAYS)
                .build();
    }

    /**
     * Khóa công ty khi tạo mới hoặc gửi duyệt tin (Không còn giới hạn số lượng tin miễn phí)
     */
    @Transactional
    public Company validateAndLockFreeQuota(Long companyId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        return companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công ty #" + companyId));
    }

    /**
     * Khóa công ty khi Admin duyệt hoặc Recruiter mở lại tin (Không còn giới hạn số lượng tin miễn phí)
     */
    @Transactional
    public Company validateAndLockFreeQuotaForJob(Long companyId, Long jobId) {
        if (companyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ID công ty không hợp lệ");
        }
        return companyRepository.findByIdWithLock(companyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công ty #" + companyId));
    }
}
