package com.kiemjob.backend.dto.application;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationAiScoreResponse {

    private Long applicationId;
    private String status; // PENDING | PROCESSING | SUCCESS | FAILED | NO_TEXT | INSUFFICIENT_DATA
    private Integer overallScore;
    private Integer skillScore;
    private Integer experienceScore;
    private Integer jobRelevanceScore;
    private Integer technologyScore;
    private Integer educationScore; // null nếu tin tuyển dụng không yêu cầu học vấn
    private Integer supplementarySkillScore; // null nếu tin tuyển dụng không yêu cầu
    private String dataSufficiency;
    private String confidence;
    private Map<String, Object> confidenceDetail;
    private List<Object> matchedSkills;
    private List<Map<String, Object>> missingSkills;
    private List<Map<String, Object>> requiredSkills;
    private List<Map<String, Object>> preferredSkills;
    private JsonNode experienceEvaluation;
    private JsonNode educationEvaluation;
    private List<Map<String, Object>> strengths;
    private List<Map<String, Object>> structuredStrengths;
    private List<Map<String, Object>> missingRequirements;
    private Map<String, Object> recommendation;
    private List<String> gaps;
    private List<String> recommendations;
    private List<Map<String, Object>> evidenceFromCv;
    private String summary;
    private String model;
    private String promptVersion;
    private LocalDateTime scoredAt;
    private boolean cached;
}
