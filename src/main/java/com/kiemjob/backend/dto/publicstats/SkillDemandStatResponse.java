package com.kiemjob.backend.dto.publicstats;

import java.io.Serializable;

public record SkillDemandStatResponse(
        String skillName,
        long jobCount
) implements Serializable {
}
