package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record UserGrowthPointResponse(
        String period,
        long newCandidates,
        long newCompanies
) implements Serializable {
}
