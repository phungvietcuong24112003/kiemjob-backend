package com.kiemjob.backend.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiModerationResponse(
        String title,
        Map<String, AiLabelResult> results
) {
}
