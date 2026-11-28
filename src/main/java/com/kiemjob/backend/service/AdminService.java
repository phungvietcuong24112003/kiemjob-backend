package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.admin.AdminAccountResponse;
import com.kiemjob.backend.dto.admin.AdminStatsResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final CompanyRepository companyRepository;
    private final JobPostRepository jobPostRepository;
    private final AccountRepository accountRepository;
    private final CandidateRepository candidateRepository;
    private final RecruiterRepository recruiterRepository;

    @Transactional(readOnly = true)
    public AdminStatsResponse getStats() {
        long totalCompanies = companyRepository.countByStatusNot(com.kiemjob.backend.entity.Company.STATUS_DELETED);
        long pendingCompanies = companyRepository.countByStatus("pending");
        long approvedCompanies = companyRepository.countByStatus("approved");

        long totalJobPosts = jobPostRepository.count();
        long draftJobPosts = jobPostRepository.search("draft", null, null).size();
        long openJobPosts = jobPostRepository.search("open", null, null).size();

        long totalAccounts = accountRepository.count();
        long totalCandidates = candidateRepository.count();
        long totalRecruiters = recruiterRepository.count();

        return new AdminStatsResponse(
                totalCompanies,
                pendingCompanies,
                approvedCompanies,
                totalJobPosts,
                draftJobPosts,
                openJobPosts,
                totalAccounts,
                totalCandidates,
                totalRecruiters
        );
    }

    @Transactional(readOnly = true)
    public List<AdminAccountResponse> getAccounts() {
        List<Account> accounts = accountRepository.findAll();
        List<AdminAccountResponse> result = new ArrayList<>();

        for (Account acc : accounts) {
            String name = acc.getEmail();
            if ("candidate".equalsIgnoreCase(acc.getRole())) {
                Candidate c = candidateRepository.findByAccountId(acc.getId()).orElse(null);
                if (c != null && c.getFullname() != null && !c.getFullname().isBlank()) {
                    name = c.getFullname();
                }
            } else if ("recruiter".equalsIgnoreCase(acc.getRole())) {
                Recruiter r = recruiterRepository.findByAccountId(acc.getId()).orElse(null);
                if (r != null && r.getFullName() != null && !r.getFullName().isBlank()) {
                    name = r.getFullName();
                }
            } else if ("admin".equalsIgnoreCase(acc.getRole())) {
                name = "Quản trị viên (" + acc.getEmail() + ")";
            }

            String status = acc.isEmailVerified() ? "Hoạt động" : "Chờ xác thực";
            result.add(new AdminAccountResponse(
                    acc.getId(),
                    acc.getEmail(),
                    name,
                    acc.getRole(),
                    acc.isEmailVerified(),
                    status,
                    acc.getCreatedAt()
            ));
        }

        return result;
    }

    @Transactional
    public AdminAccountResponse toggleAccountVerify(Long id) {
        Account acc = accountRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản"));

        acc.setEmailVerified(!acc.isEmailVerified());
        accountRepository.save(acc);

        String name = acc.getEmail();
        if ("candidate".equalsIgnoreCase(acc.getRole())) {
            Candidate c = candidateRepository.findByAccountId(acc.getId()).orElse(null);
            if (c != null && c.getFullname() != null) name = c.getFullname();
        } else if ("recruiter".equalsIgnoreCase(acc.getRole())) {
            Recruiter r = recruiterRepository.findByAccountId(acc.getId()).orElse(null);
            if (r != null && r.getFullName() != null) name = r.getFullName();
        }

        String status = acc.isEmailVerified() ? "Hoạt động" : "Chờ xác thực";
        return new AdminAccountResponse(
                acc.getId(),
                acc.getEmail(),
                name,
                acc.getRole(),
                acc.isEmailVerified(),
                status,
                acc.getCreatedAt()
        );
    }
}
