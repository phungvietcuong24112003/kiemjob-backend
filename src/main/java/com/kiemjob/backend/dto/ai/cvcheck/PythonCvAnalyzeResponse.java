package com.kiemjob.backend.dto.ai.cvcheck;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PythonCvAnalyzeResponse {

    private Boolean success;
    private Double qualityScore;
    private JsonNode parsedData;
    private JsonNode scoring;
    private JsonNode personalInfo;
    private List<String> skills;
    private JsonNode experience;
    private JsonNode education;
    private JsonNode projects;
    private List<String> certificates;
    private String summary;
    private List<String> strengths;
    private List<String> weaknesses;
    private List<String> suggestions;
    private String language;
    private String algorithmVersion;
}
