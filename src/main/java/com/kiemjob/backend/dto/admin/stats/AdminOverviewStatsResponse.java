package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record AdminOverviewStatsResponse(
        KpiMetric revenue,
        KpiMetric successfulTransactions,
        KpiMetric newCompanies,
        KpiMetric newJobPosts,
        KpiMetric totalApplications,
        KpiMetric hiredCandidates,
        double applyToInterviewRate,
        double interviewToHiredRate,
        double applyToHiredRate,
        double prevApplyToHiredRate
) implements Serializable {
}
