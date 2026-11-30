package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record ProvinceStatResponse(
        Long provinceId,
        String provinceName,
        long jobCount
) implements Serializable {
}
