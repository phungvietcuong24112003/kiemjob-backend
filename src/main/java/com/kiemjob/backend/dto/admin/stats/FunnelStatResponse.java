package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record FunnelStatResponse(
        long views,
        long applications,
        long interviews,
        long hired,
        double viewToApplyRate,
        double applyToInterviewRate,
        double interviewToHiredRate,
        double overallConversionRate
) implements Serializable {
}
