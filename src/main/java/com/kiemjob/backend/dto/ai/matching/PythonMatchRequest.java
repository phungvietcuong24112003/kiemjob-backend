package com.kiemjob.backend.dto.ai.matching;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PythonMatchRequest {

    private CvPayload cv;
    private JobPayload job;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CvPayload {
        @JsonProperty("cv_id")
        private Long cvId;
        @JsonProperty("raw_text")
        private String rawText;
        @JsonProperty("parsed_profile")
        private ParsedProfile parsedProfile;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParsedProfile {
        private List<String> skills;
        @JsonProperty("years_experience")
        private Double yearsExperience;
        @JsonProperty("education_level")
        private String educationLevel;
        @JsonProperty("job_titles")
        private List<String> jobTitles;
        private String summary;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JobPayload {
        @JsonProperty("job_id")
        private Long jobId;
        private String title;
        private String category;
        private List<String> specializations;
        @JsonProperty("required_skills_from_db")
        private List<String> requiredSkillsFromDb;
        @JsonProperty("explicit_required_skills")
        private List<String> explicitRequiredSkills;
        @JsonProperty("education_requirement")
        private String educationRequirement;
        @JsonProperty("working_mode")
        private String workingMode;
        private String description;
        private String requirements;
        private String benefits;
    }
}
