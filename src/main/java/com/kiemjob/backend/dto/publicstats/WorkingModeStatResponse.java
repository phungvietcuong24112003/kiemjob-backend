package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record WorkingModeStatResponse(
        String workingMode,
        String label,
        long jobCount,
        double percentage
) implements Serializable {
}
