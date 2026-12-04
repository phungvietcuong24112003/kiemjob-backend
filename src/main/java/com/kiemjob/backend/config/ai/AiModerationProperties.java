package com.kiemjob.backend.config.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "ai.moderation")
@Getter
@Setter
public class AiModerationProperties {
    private String baseUrl = "https://kiemjob-ai-moderation.onrender.com";
    private int timeout = 45000;
    private long batchDelayMs = 1500;
}
