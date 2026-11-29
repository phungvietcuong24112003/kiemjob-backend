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

    public record ParsedSkillGroup(
            String operator,
            List<String> skills
    ) {}

    public record ParsedQueryData(
            String intent,
            String industry,
            String jobTitle,
            List<String> extractedRolePhrases,
            List<ParsedSkillGroup> requiredSkillGroups,
            List<String> preferredSkills,
            String candidateLocation,
            String workLocation,
            String location,
            Double minYears,
            String educationLevel,
            Integer requestedCount,
            boolean needsClarification,
            String clarificationMessage,
            double confidence
    ) {}

    public record QueryParseOutcome(
            String source, // "AI" | "JAVA_FALLBACK_TIMEOUT" | "JAVA_FALLBACK_ERROR"
            ParsedQueryData data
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

    /**
     * Gọi Python AI Service (/api/v1/search/parse-query) để phân tích câu chat tự nhiên.
     * Phân biệt rõ timeout / mất kết nối với lỗi JSON / HTTP 5xx.
     */
    @SuppressWarnings("unchecked")
    public QueryParseOutcome parseSearchQuery(String query) {
        if (query == null || query.isBlank()) {
            return new QueryParseOutcome("JAVA_FALLBACK_ERROR", null);
        }
        try {
            String rawJson = aiMatchingRestClient.post()
                    .uri("/api/v1/search/parse-query")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", query))
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                return new QueryParseOutcome("JAVA_FALLBACK_ERROR", null);
            }

            Map<String, Object> m = objectMapper.readValue(rawJson, Map.class);
            List<ParsedSkillGroup> groups = new java.util.ArrayList<>();
            if (m.get("required_skill_groups") instanceof List<?> rawGroups) {
                for (Object gObj : rawGroups) {
                    if (gObj instanceof Map<?, ?> gm) {
                        String op = gm.get("operator") != null ? gm.get("operator").toString() : "AND";
                        List<String> sks = gm.get("skills") instanceof List<?> sl
                                ? sl.stream().map(Object::toString).toList()
                                : List.of();
                        if (!sks.isEmpty()) {
                            groups.add(new ParsedSkillGroup(op, sks));
                        }
                    }
                }
            }

            ParsedQueryData data = new ParsedQueryData(
                    strOrNull(m.get("intent")),
                    strOrNull(m.get("industry")),
                    strOrNull(m.get("job_title")),
                    toStringList(m.get("extracted_role_phrases")),
                    groups,
                    toStringList(m.get("preferred_skills")),
                    strOrNull(m.get("candidate_location")),
                    strOrNull(m.get("work_location")),
                    strOrNull(m.get("location")),
                    m.get("min_years") instanceof Number n ? n.doubleValue() : null,
                    strOrNull(m.get("education_level")),
                    m.get("requested_count") instanceof Number n ? n.intValue() : null,
                    Boolean.TRUE.equals(m.get("needs_clarification")),
                    strOrNull(m.get("clarification_message")),
                    m.get("confidence") instanceof Number n ? n.doubleValue() : 0.0
            );
            return new QueryParseOutcome("AI", data);
        } catch (org.springframework.web.client.ResourceAccessException ex) {
            log.warn("Python AI parseSearchQuery timeout/mất kết nối: {}", ex.getMessage());
            return new QueryParseOutcome("JAVA_FALLBACK_TIMEOUT", null);
        } catch (Exception ex) {
            log.warn("Python AI parseSearchQuery lỗi dữ liệu/HTTP: {}", ex.getMessage());
            return new QueryParseOutcome("JAVA_FALLBACK_ERROR", null);
        }
    }

    private static String strOrNull(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static List<String> toStringList(Object o) {
        if (o instanceof List<?> list) {
            return list.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
        }
        return List.of();
    }
}
