package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record PublicOverviewStatsResponse(
        long openJobsNow,
        long approvedCompaniesNow,
        long newApprovedJobsInPeriod,
        Double newJobsChangePercent,
        long applicationsInPeriod,
        Double applicationsChangePercent,
        Long overallMedianSalaryVnd,
        long salarySampleCount
) implements Serializable {
}
