package com.kiemjob.backend.config.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "ai.service.cv-check")
@Getter
@Setter
public class AiCvCheckProperties {

    /**
     * URL của Python AI Service trên Render hoặc localhost.
     */
    private String baseUrl = "https://kiemjob-ai-check-cv.onrender.com";

    /**
     * Timeout kết nối và đọc phản hồi (ms). Dự phòng 45s cho Render Free tier cold start.
     */
    private int timeout = 45000;

    /**
     * Secret key nội bộ gửi qua header X-Internal-Secret để bảo mật liên lạc giữa Spring Boot và Python.
     */
    private String apiKey = "kiemjob_secret_default";
}
