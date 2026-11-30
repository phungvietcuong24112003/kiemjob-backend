package com.kiemjob.backend.config.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "ai.service.cv-search")
@Getter
@Setter
public class AiCvSearchProperties {

    /**
     * URL của Python Service ai-service-cv-search trên Render hoặc localhost.
     */
    private String baseUrl = "https://kiemjob-ai-service-cv-search.onrender.com";

    /**
     * Timeout kết nối và đọc phản hồi (ms). Dự phòng 45s cho Render Free tier cold start.
     */
    private int timeout = 45000;

    /**
     * Secret key nội bộ gửi qua header X-Internal-Secret.
     */
    private String apiKey = "kiemjob_secret_key_change_in_prod";
}
