package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record CategoryMedianSalaryResponse(
        String categoryName,
        long medianSalaryVnd,
        long sampleCount
) implements Serializable {
}
