package com.kiemjob.backend.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.cvcheck.PythonCvAnalyzeRequest;
import com.kiemjob.backend.dto.ai.cvcheck.PythonCvAnalyzeResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class PythonCvCheckClient {

    private final RestClient aiCvCheckRestClient;
    private final ObjectMapper objectMapper;

    public PythonCvCheckClient(
            @Qualifier("aiCvCheckRestClient") RestClient aiCvCheckRestClient,
            ObjectMapper objectMapper
    ) {
        this.aiCvCheckRestClient = aiCvCheckRestClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Gửi nội dung văn bản CV sang Python AI Service (FastAPI) để phân tích và chấm điểm chất lượng 100 điểm.
     * Đọc thô String để tránh xung đột ObjectMapper giữa Spring Web và Jackson JsonNode.
     *
     * @param cvText Văn bản thuần trích xuất từ file PDF CV
     * @return Kết quả phân tích chất lượng CV từ Python
     */
    public PythonCvAnalyzeResponse analyzeCv(String cvText) {
        if (cvText == null || cvText.isBlank()) {
            throw new IllegalArgumentException("Nội dung văn bản CV không được để trống khi gọi AI Service");
        }

        PythonCvAnalyzeRequest request = PythonCvAnalyzeRequest.builder()
                .text(cvText)
                .algorithmVersion("v1")
                .build();

        try {
            log.info("Gửi yêu cầu phân tích CV sang Python AI Service (độ dài văn bản: {} ký tự)", cvText.length());

            String rawJson = aiCvCheckRestClient.post()
                    .uri("/api/v1/cv/analyze")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("Phản hồi rỗng từ Python AI Service");
            }

            JsonNode root = objectMapper.readTree(rawJson);

            Double qualityScore = root.has("qualityScore") ? root.get("qualityScore").asDouble(0.0) : 0.0;
            String summary = root.has("summary") ? root.get("summary").asText("") : "";

            List<String> suggestions = new ArrayList<>();
            JsonNode suggNode = root.path("suggestions");
            if (suggNode.isArray()) {
                for (JsonNode s : suggNode) {
                    if (s != null && !s.isNull()) {
                        suggestions.add(s.asText());
                    }
                }
            }

            List<String> strengths = new ArrayList<>();
            JsonNode strengthsNode = root.path("strengths");
            if (strengthsNode.isMissingNode() || !strengthsNode.isArray()) {
                strengthsNode = root.path("parsedData").path("strengths");
            }
            if (strengthsNode.isArray()) {
                for (JsonNode st : strengthsNode) {
                    if (st != null && !st.isNull()) {
                        strengths.add(st.asText());
                    }
                }
            }

            List<String> weaknesses = new ArrayList<>();
            JsonNode weaknessesNode = root.path("weaknesses");
            if (weaknessesNode.isMissingNode() || !weaknessesNode.isArray()) {
                weaknessesNode = root.path("parsedData").path("weaknesses");
            }
            if (weaknessesNode.isArray()) {
                for (JsonNode wk : weaknessesNode) {
                    if (wk != null && !wk.isNull()) {
                        weaknesses.add(wk.asText());
                    }
                }
            }

            JsonNode parsedDataNode = root.path("parsedData");
            if (parsedDataNode.isMissingNode() || parsedDataNode.isNull()) {
                parsedDataNode = root;
            }

            JsonNode scoringNode = parsedDataNode.path("scoring");
            if (scoringNode.isMissingNode()) {
                scoringNode = root.path("scoring");
            }

            JsonNode personalInfoNode = parsedDataNode.path("personalInfo");
            if (personalInfoNode.isMissingNode()) {
                personalInfoNode = root.path("personalInfo");
            }

            List<String> skills = new ArrayList<>();
            JsonNode skillsNode = parsedDataNode.path("searchProfile").path("skills");
            if (skillsNode.isMissingNode() || !skillsNode.isArray()) {
                skillsNode = root.path("skills");
            }
            if (skillsNode.isArray()) {
                for (JsonNode sk : skillsNode) {
                    if (sk != null && !sk.isNull()) {
                        skills.add(sk.asText());
                    }
                }
            }

            String algorithmVersion = root.path("algorithmVersion").asText("v1-python-rule-based");

            PythonCvAnalyzeResponse response = PythonCvAnalyzeResponse.builder()
                    .success(true)
                    .qualityScore(qualityScore)
                    .summary(summary)
                    .strengths(strengths)
                    .weaknesses(weaknesses)
                    .suggestions(suggestions)
                    .parsedData(parsedDataNode)
                    .scoring(scoringNode)
                    .personalInfo(personalInfoNode)
                    .skills(skills)
                    .algorithmVersion(algorithmVersion)
                    .build();

            log.info("Nhận phản hồi từ Python AI Service: QualityScore={}, SuggestionsCount={}, SkillsCount={}",
                    response.getQualityScore(),
                    suggestions.size(),
                    skills.size());

            return response;

        } catch (RestClientResponseException ex) {
            log.error("Python AI Service trả về lỗi HTTP {} - {}: {}",
                    ex.getStatusCode(), ex.getStatusText(), ex.getResponseBodyAsString());
            throw new RuntimeException("Python AI Service HTTP " + ex.getStatusCode().value() + ": " + ex.getStatusText(), ex);
        } catch (Exception ex) {
            log.error("Lỗi khi kết nối tới Python AI Service: {}", ex.getMessage());
            throw new RuntimeException("Không thể kết nối tới Python AI Service: " + ex.getMessage(), ex);
        }
    }
}
