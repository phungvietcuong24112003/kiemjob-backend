package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record TopCompanyStatResponse(
        int rank,
        Long companyId,
        String companyName,
        String logoUrl,
        long hiredCount,
        long jobCount,
        long applicationCount,
        double hireRate
) implements Serializable {
}
