package com.kiemjob.backend.dto.cv;

import com.fasterxml.jackson.databind.JsonNode;
import com.kiemjob.backend.entity.CvAnalysis;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class CvAnalysisResponse {

    private Long id;
    private Long cvId;
    private JsonNode parsedData;
    private String summary;
    private BigDecimal qualityScore;
    private String suggestions;
    private List<String> strengths;
    private List<String> weaknesses;
    private String analysisStatus;
    private LocalDateTime analyzedAt;
    private String contentHash;
    private String promptVersion;
    private Integer attemptCount;
    private String lastError;
    private LocalDateTime updatedAt;
    private String dataSource;

    public static CvAnalysisResponse fromEntity(CvAnalysis analysis) {
        String source = null;
        if (analysis.getParsedData() != null && analysis.getParsedData().has("dataSource")) {
            source = analysis.getParsedData().get("dataSource").asText(null);
        }

        List<String> strengthsList = new ArrayList<>();
        List<String> weaknessesList = new ArrayList<>();
        if (analysis.getParsedData() != null) {
            JsonNode strNode = analysis.getParsedData().path("strengths");
            if (strNode.isArray() && !strNode.isEmpty()) {
                for (JsonNode s : strNode) {
                    if (s != null && !s.isNull()) {
                        strengthsList.add(s.asText());
                    }
                }
            } else {
                // Fallback cho bản ghi cũ: tự động trích xuất ưu điểm từ scoring >= 75%
                JsonNode scoringNode = analysis.getParsedData().path("scoring");
                if (scoringNode.isObject()) {
                    scoringNode.fields().forEachRemaining(entry -> {
                        JsonNode item = entry.getValue();
                        if (item.isObject()) {
                            double score = item.path("score").asDouble(0.0);
                            double maxScore = item.path("maxScore").asDouble(10.0);
                            if (maxScore > 0 && (score / maxScore) >= 0.75) {
                                String reason = item.path("reason").asText("");
                                if (!reason.isBlank() && !reason.toLowerCase().contains("thiếu") && !reason.toLowerCase().contains("sơ sài")) {
                                    strengthsList.add(reason);
                                }
                            }
                        }
                    });
                }
            }

            JsonNode weakNode = analysis.getParsedData().path("weaknesses");
            if (weakNode.isArray() && !weakNode.isEmpty()) {
                for (JsonNode w : weakNode) {
                    if (w != null && !w.isNull()) {
                        weaknessesList.add(w.asText());
                    }
                }
            } else {
                // Fallback cho bản ghi cũ: tự động trích xuất hạn chế từ scoring < 60%
                JsonNode scoringNode = analysis.getParsedData().path("scoring");
                if (scoringNode.isObject()) {
                    scoringNode.fields().forEachRemaining(entry -> {
                        JsonNode item = entry.getValue();
                        if (item.isObject()) {
                            double score = item.path("score").asDouble(0.0);
                            double maxScore = item.path("maxScore").asDouble(10.0);
                            if (maxScore > 0 && (score / maxScore) < 0.6) {
                                String reason = item.path("reason").asText("");
                                if (!reason.isBlank()) {
                                    weaknessesList.add(reason);
                                }
                            }
                        }
                    });
                }
            }
        }

        return CvAnalysisResponse.builder()
                .id(analysis.getId())
                .cvId(analysis.getCv() != null ? analysis.getCv().getId() : null)
                .parsedData(analysis.getParsedData())
                .summary(analysis.getSummary())
                .qualityScore(analysis.getQualityScore())
                .suggestions(analysis.getSuggestions())
                .strengths(strengthsList)
                .weaknesses(weaknessesList)
                .analysisStatus(analysis.getAnalysisStatus())
                .analyzedAt(analysis.getAnalyzedAt())
                .contentHash(analysis.getContentHash())
                .promptVersion(analysis.getPromptVersion())
                .attemptCount(analysis.getAttemptCount())
                .lastError(analysis.getLastError())
                .updatedAt(analysis.getUpdatedAt())
                .dataSource(source)
                .build();
    }
}
