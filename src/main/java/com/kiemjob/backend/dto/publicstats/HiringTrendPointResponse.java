package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record HiringTrendPointResponse(
        String period,
        long newJobs,
        long applications
) implements Serializable {
}
