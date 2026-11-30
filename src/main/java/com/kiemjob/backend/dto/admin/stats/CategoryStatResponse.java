package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record CategoryStatResponse(
        Long categoryId,
        String categoryName,
        long jobCount,
        long applicationCount
) implements Serializable {
}
