package com.kiemjob.backend.service;

import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobExpirationService {

    private final CompanyRepository companyRepository;
    private final JobPostRepository jobPostRepository;

    /**
     * Xử lý hết hạn cho từng tin trả phí (PAID) trong transaction độc lập (REQUIRES_NEW)
     * Đảm bảo thứ tự khóa chống deadlock: Company -> JobPost.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean processExpireSinglePaidJob(Long jobId, LocalDateTime now) {
        if (jobId == null) {
            return false;
        }

        Long companyId = jobPostRepository.findCompanyIdByJobId(jobId).orElse(null);
        if (companyId == null) {
            log.warn("Cannot find companyId for JobPost #{}", jobId);
            return false;
        }

        // 1. Khóa Company trước
        companyRepository.findByIdWithLock(companyId);

        // 2. Khóa JobPost sau
        JobPost jobPost = jobPostRepository.findByIdWithLock(jobId).orElse(null);
        if (jobPost == null) {
            return false;
        }

        // 3. Kiểm tra điều kiện hết hạn
        if ("open".equalsIgnoreCase(jobPost.getStatus())
                && "PAID".equalsIgnoreCase(jobPost.getPostingType())
                && jobPost.getPaidUntil() != null
                && jobPost.getPaidUntil().isBefore(now)) {

            jobPost.setStatus("expired");
            jobPostRepository.save(jobPost);
            log.info("JobPost #{} has expired (paidUntil was {}). Status set to 'expired'.", jobId, jobPost.getPaidUntil());
            return true;
        }

        return false;
    }
}
