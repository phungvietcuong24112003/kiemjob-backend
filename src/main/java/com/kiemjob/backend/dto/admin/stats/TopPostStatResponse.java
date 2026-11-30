package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;
import java.time.LocalDateTime;

public record TopPostStatResponse(
        int rank,
        Long jobId,
        String title,
        Long companyId,
        String companyName,
        String categoryName,
        long applicationCount,
        long hiredCount,
        LocalDateTime postedAt,
        String status
) implements Serializable {
}
