package com.kiemjob.backend.dto.job;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JobPostingQuotaResponse {
    private long usedFreeJobs;
    private long maxFreeJobs;
    private long remainingFreeJobs;
    private boolean isFreeAvailable;
    private long pricePerDay;
    private int minDurationDays;
    private int maxDurationDays;
}
