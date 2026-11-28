package com.kiemjob.backend.dto.ai.matching;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
public class PythonMatchResponse {

    @JsonProperty("overall_score")
    private Integer overallScore;

    @JsonProperty("skill_score")
    private Integer skillScore;

    @JsonProperty("experience_score")
    private Integer experienceScore;

    @JsonProperty("job_relevance_score")
    private Integer jobRelevanceScore;

    @JsonProperty("technology_score")
    private Integer technologyScore;

    @JsonProperty("education_score")
    private Integer educationScore;

    @JsonProperty("supplementary_skill_score")
    private Integer supplementarySkillScore;

    @JsonProperty("data_sufficiency")
    private String dataSufficiency;

    private String confidence;

    @JsonProperty("matched_skills")
    private List<Map<String, Object>> matchedSkills;

    @JsonProperty("missing_skills")
    private List<Map<String, Object>> missingSkills;

    @JsonProperty("required_skills")
    private List<Map<String, Object>> requiredSkills;

    @JsonProperty("preferred_skills")
    private List<Map<String, Object>> preferredSkills;

    @JsonProperty("experience_evaluation")
    private JsonNode experienceEvaluation;

    @JsonProperty("education_evaluation")
    private JsonNode educationEvaluation;

    private List<String> strengths;
    private List<String> weaknesses;
    private List<String> recommendations;

    @JsonProperty("structured_strengths")
    private List<Map<String, Object>> structuredStrengths;

    @JsonProperty("missing_requirements")
    private List<Map<String, Object>> missingRequirements;

    private Map<String, Object> recommendation;

    @JsonProperty("confidence_detail")
    private Map<String, Object> confidenceDetail;

    @JsonProperty("evidence_from_cv")
    private List<Map<String, Object>> evidenceFromCv;

    @JsonProperty("analysis_summary")
    private String analysisSummary;

    @JsonProperty("algorithm_version")
    private String algorithmVersion;
}
