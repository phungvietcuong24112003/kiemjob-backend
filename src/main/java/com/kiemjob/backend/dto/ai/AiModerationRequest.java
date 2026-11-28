package com.kiemjob.backend.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiModerationRequest(
        String title,
        String description
) {
}
