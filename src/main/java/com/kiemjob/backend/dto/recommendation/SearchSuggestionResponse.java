package com.kiemjob.backend.dto.recommendation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SearchSuggestionResponse {

    @Builder.Default
    private List<SearchHistoryItem> recentSearches = new ArrayList<>();

    @Builder.Default
    private List<String> personalizedKeywords = new ArrayList<>();

    @Builder.Default
    private List<String> trendingKeywords = new ArrayList<>();

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SearchHistoryItem {
        private Long id;
        private String keyword;
        private LocalDateTime searchedAt;
    }
}
