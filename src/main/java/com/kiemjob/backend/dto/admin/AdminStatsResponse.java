package com.kiemjob.backend.dto.admin;

public record AdminStatsResponse(
        long totalCompanies,
        long pendingCompanies,
        long approvedCompanies,
        long totalJobPosts,
        long draftJobPosts,
        long openJobPosts,
        long totalAccounts,
        long totalCandidates,
        long totalRecruiters
) {}
