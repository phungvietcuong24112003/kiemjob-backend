package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record ProvinceJobStatResponse(
        String provinceName,
        long jobCount
) implements Serializable {
}
