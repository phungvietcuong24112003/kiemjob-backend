package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record CategorySupplyDemandResponse(
        String categoryName,
        long jobCount,
        long applicationCount,
        double applicationsPerJob
) implements Serializable {
}
