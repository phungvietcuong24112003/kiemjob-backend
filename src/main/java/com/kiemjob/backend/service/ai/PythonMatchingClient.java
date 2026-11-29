package com.kiemjob.backend.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.matching.PythonMatchRequest;
import com.kiemjob.backend.dto.ai.matching.PythonMatchResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class PythonMatchingClient {

    public record IndustryMatchCandidate(
            Long cvId,
            String summary,
            List<String> skills,
            List<String> jobTitles,
            Double yearsExperience
    ) {}

    public record IndustryMatchScore(
            Long cvId,
            int overallScore,
            List<String> matchedSkills,
            String matchLevel,
            String reason
    ) {}

    private final RestClient aiMatchingRestClient;
    private final ObjectMapper objectMapper;

    public PythonMatchingClient(
            @Qualifier("aiMatchingRestClient") RestClient aiMatchingRestClient,
            ObjectMapper objectMapper
    ) {
        this.aiMatchingRestClient = aiMatchingRestClient;
        this.objectMapper = objectMapper;
    }

    public PythonMatchResponse matchCvAndJob(PythonMatchRequest request) {
        Long cvId = request.getCv() != null ? request.getCv().getCvId() : null;
        Long jobId = request.getJob() != null ? request.getJob().getJobId() : null;
        int cvLen = (request.getCv() != null && request.getCv().getRawText() != null)
                ? request.getCv().getRawText().length() : 0;

        try {
            log.info("Gửi yêu cầu AI CV-Job Matching sang Python Service: cvId={}, jobId={}, cvLen={}",
                    cvId, jobId, cvLen);

            String rawJson = aiMatchingRestClient.post()
                    .uri("/api/v1/match")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("Phản hồi rỗng từ dịch vụ Python CV-Job Matching");
            }

            return objectMapper.readValue(rawJson, PythonMatchResponse.class);
        } catch (RestClientResponseException ex) {
            log.error("Python Matching Service trả lỗi HTTP {}: {}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new IllegalStateException("Lỗi gọi Python Matching Service: HTTP " + ex.getStatusCode().value(), ex);
        } catch (Exception ex) {
            log.error("Không thể kết nối Python Matching Service cho cvId={}, jobId={}: {}",
                    cvId, jobId, ex.getMessage());
            throw new IllegalStateException("Dịch vụ phân tích CV-Job tạm thời không khả dụng: " + ex.getMessage(), ex);
        }
    }

    /**
     * Gọi Python AI Service để chấm điểm và lọc danh sách CV theo ngành nghề đa lĩnh vực.
     * Trả về map cvId -> IndustryMatchScore (hoặc null nếu service tạm thời không khả dụng).
     */
    @SuppressWarnings("unchecked")
    public Map<Long, IndustryMatchScore> searchCvsByIndustry(
            String industry,
            List<IndustryMatchCandidate> candidates,
            int threshold
    ) {
        if (industry == null || industry.isBlank() || candidates == null || candidates.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<Map<String, Object>> payloadCandidates = candidates.stream().map(c -> {
                Map<String, Object> profile = new HashMap<>();
                profile.put("skills", c.skills() != null ? c.skills() : List.of());
                profile.put("job_titles", c.jobTitles() != null ? c.jobTitles() : List.of());
                profile.put("years_experience", c.yearsExperience());
                profile.put("summary", c.summary());

                Map<String, Object> item = new HashMap<>();
                item.put("cv_id", c.cvId());
                item.put("raw_text", c.summary() != null ? c.summary() : "");
                item.put("summary", c.summary());
                item.put("parsed_profile", profile);
                return item;
            }).toList();

            Map<String, Object> body = new HashMap<>();
            body.put("industry", industry);
            body.put("candidates", payloadCandidates);
            body.put("threshold", threshold);

            String rawJson = aiMatchingRestClient.post()
                    .uri("/api/v1/cv/search-by-industry")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                return null;
            }
            Map<String, Object> parsed = objectMapper.readValue(rawJson, Map.class);
            Object resultsObj = parsed.get("results");
            if (!(resultsObj instanceof List<?> resultsList)) {
                return Collections.emptyMap();
            }

            Map<Long, IndustryMatchScore> scoreMap = new HashMap<>();
            for (Object entry : resultsList) {
                if (!(entry instanceof Map<?, ?> m)) continue;
                Object cvIdObj = m.get("cv_id");
                if (cvIdObj == null) continue;
                Long cvId = Long.valueOf(cvIdObj.toString());
                int overall = m.get("overall_score") instanceof Number n ? n.intValue() : 0;
                List<String> matchedSkills = m.get("matched_skills") instanceof List<?> sk
                        ? sk.stream().map(Object::toString).toList()
                        : List.of();
                String matchLevel = m.get("match_level") != null ? m.get("match_level").toString() : "";
                String reason = m.get("reason") != null ? m.get("reason").toString() : "";
                scoreMap.put(cvId, new IndustryMatchScore(cvId, overall, matchedSkills, matchLevel, reason));
            }
            return scoreMap;
        } catch (Exception ex) {
            log.warn("Không thể gọi Python Industry Search cho industry='{}', chuyển sang fallback Java: {}",
                    industry, ex.getMessage());
            return null;
        }
    }
}
