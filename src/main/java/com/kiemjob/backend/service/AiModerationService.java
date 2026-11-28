package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.AiLabelResult;
import com.kiemjob.backend.dto.ai.AiModerationRequest;
import com.kiemjob.backend.dto.ai.AiModerationResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class AiModerationService {

    public static final List<String> REQUIRED_LABELS = List.of(
            "UPFRONT_FEE_REQUEST",
            "JOB_SCAM",
            "PYRAMID_INVEST",
            "TOXIC_CONTENT",
            "DISCRIMINATION",
            "SPAM_ADS"
    );

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_DESCRIPTION_LENGTH = 5000;

    private final RestClient aiModerationRestClient;
    private final ObjectMapper objectMapper;

    public AiModerationService(
            @Qualifier("aiModerationRestClient") RestClient aiModerationRestClient,
            ObjectMapper objectMapper
    ) {
        this.aiModerationRestClient = aiModerationRestClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Gửi yêu cầu kiểm duyệt nội dung tin tuyển dụng tới Render AI Service.
     *
     * @param title       Tiêu đề tin tuyển dụng
     * @param description Nội dung chi tiết tin tuyển dụng
     * @return Kết quả phân loại đa nhãn gồm 6 nhóm vi phạm
     */
    public AiModerationResponse moderate(String title, String description) {
        String sanitizedTitle = sanitizeAndTruncate(title, MAX_TITLE_LENGTH);
        String sanitizedDescription = sanitizeAndTruncate(description, MAX_DESCRIPTION_LENGTH);

        AiModerationRequest requestPayload = new AiModerationRequest(sanitizedTitle, sanitizedDescription);

        try {
            log.info("Gửi yêu cầu kiểm duyệt bài đăng tới AI Moderation Service: title='{}'", sanitizedTitle);

            String responseBody = aiModerationRestClient.post()
                    .uri("/predict")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestPayload)
                    .retrieve()
                    .body(String.class);

            return parseAndValidateResponse(responseBody, sanitizedTitle);

        } catch (RestClientResponseException ex) {
            log.error("AI Moderation API trả về lỗi HTTP {} - {}: {}",
                    ex.getStatusCode(), ex.getStatusText(), ex.getResponseBodyAsString());
            throw new RuntimeException("AI Moderation Service HTTP " + ex.getStatusCode().value() + ": " + ex.getStatusText(), ex);
        } catch (Exception ex) {
            log.error("Lỗi khi kết nối tới AI Moderation Service: {}", ex.getMessage());
            throw new RuntimeException("Không thể kết nối tới AI Moderation Service: " + ex.getMessage(), ex);
        }
    }

    private String sanitizeAndTruncate(String input, int maxLength) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        if (trimmed.length() > maxLength) {
            return trimmed.substring(0, maxLength);
        }
        return trimmed;
    }

    private AiModerationResponse parseAndValidateResponse(String rawJson, String fallbackTitle) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalStateException("Phản hồi từ AI Moderation API rỗng.");
        }

        try {
            JsonNode rootNode = objectMapper.readTree(rawJson);
            String responseTitle = rootNode.path("title").asText(fallbackTitle);

            JsonNode resultsNode = rootNode.path("results");
            if (resultsNode.isMissingNode() || !resultsNode.isObject()) {
                throw new IllegalArgumentException("Phản hồi từ AI thiếu trường 'results' dạng JSON Object.");
            }

            Map<String, AiLabelResult> validatedResults = new LinkedHashMap<>();

            for (String label : REQUIRED_LABELS) {
                if (!resultsNode.has(label)) {
                    log.warn("Phản hồi kiểm duyệt thiếu nhãn: {}. Gán mặc định an toàn.", label);
                    validatedResults.put(label, new AiLabelResult(0, 0.0));
                    continue;
                }

                JsonNode labelNode = resultsNode.get(label);
                int prediction = labelNode.path("prediction").asInt(0);
                if (prediction != 0 && prediction != 1) {
                    prediction = prediction > 0 ? 1 : 0;
                }

                double probability = labelNode.path("probability").asDouble(0.0);
                if (Double.isNaN(probability) || probability < 0.0) {
                    probability = 0.0;
                } else if (probability > 1.0) {
                    probability = 1.0;
                }

                // Làm tròn 4 chữ số thập phân cho xác suất
                probability = Math.round(probability * 10000.0) / 10000.0;

                validatedResults.put(label, new AiLabelResult(prediction, probability));
            }

            return new AiModerationResponse(responseTitle, validatedResults);

        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.error("Lỗi khi giải mã và xác thực JSON từ AI Moderation Service: {}", e.getMessage());
            throw new IllegalArgumentException("Không thể phân tích dữ liệu JSON phản hồi từ AI Moderation Service: " + e.getMessage(), e);
        }
    }
}
