package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.recommendation.SearchSuggestionResponse;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateSearchHistory;
import com.kiemjob.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SearchSuggestionServiceTest {

    @Mock
    private CandidateSearchHistoryRepository searchHistoryRepository;

    @Mock
    private CandidateJobInteractionRepository interactionRepository;

    @Mock
    private CandidateRepository candidateRepository;

    @Mock
    private CvRepository cvRepository;

    @Mock
    private CvAnalysisRepository cvAnalysisRepository;

    @Mock
    private JobPostRepository jobPostRepository;

    @Mock
    private SkillRepository skillRepository;

    @Mock
    private JobsCategoryRepository jobsCategoryRepository;

    @InjectMocks
    private SearchSuggestionService searchSuggestionService;

    private Candidate candidate;

    @BeforeEach
    void setUp() {
        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 1L);
        candidate.setAccountId(100L);
    }

    @Test
    @DisplayName("Lưu từ khóa tìm kiếm thành công và không vượt quá giới hạn 5 mục")
    void saveSearchKeyword_success() {
        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));
        when(candidateRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(candidate));
        when(searchHistoryRepository.countByCandidate_Id(1L)).thenReturn(4L);

        searchSuggestionService.saveSearchKeyword(100L, "  Java   Developer  ");

        verify(searchHistoryRepository).deleteOlderThanByCandidateId(eq(1L), any(LocalDateTime.class));
        verify(searchHistoryRepository).upsertKeyword(eq(1L), eq("Java Developer"), any(LocalDateTime.class));
        verify(searchHistoryRepository, never()).deleteOldestByCandidateId(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Giới hạn tối đa 5 từ khóa: Đến từ khóa thứ 6, tự động xóa từ khóa cũ nhất")
    void saveSearchKeyword_overflow6_deletesOldest() {
        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));
        when(candidateRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(candidate));
        when(searchHistoryRepository.countByCandidate_Id(1L)).thenReturn(6L);

        searchSuggestionService.saveSearchKeyword(100L, "PostgreSQL");

        verify(searchHistoryRepository).deleteOlderThanByCandidateId(eq(1L), any(LocalDateTime.class));
        verify(searchHistoryRepository).upsertKeyword(eq(1L), eq("PostgreSQL"), any(LocalDateTime.class));
        verify(searchHistoryRepository).deleteOldestByCandidateId(1L, 1);
    }

    @Test
    @DisplayName("Bỏ qua từ khóa quá ngắn hoặc khoảng trắng rỗng")
    void saveSearchKeyword_tooShortOrBlank_ignored() {
        searchSuggestionService.saveSearchKeyword(100L, "   ");
        searchSuggestionService.saveSearchKeyword(100L, "a");

        verify(candidateRepository, never()).findByAccountId(anyLong());
        verify(searchHistoryRepository, never()).upsertKeyword(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("Autocomplete gợi ý kết hợp từ tiêu đề, kỹ năng và danh mục")
    void getAutocompleteSuggestions_combinesResults() {
        when(jobPostRepository.findDistinctTitlesMatching("jav", 5)).thenReturn(List.of("Java Developer"));
        when(skillRepository.findNamesMatching("jav", 4)).thenReturn(List.of("Java Core", "JavaScript"));
        when(jobsCategoryRepository.findNamesMatching("jav", 3)).thenReturn(List.of());

        List<String> suggestions = searchSuggestionService.getAutocompleteSuggestions("jav");

        assertThat(suggestions).containsExactly("Java Developer", "Java Core", "JavaScript");
    }

    @Test
    @DisplayName("Xóa một từ khóa và xóa toàn bộ lịch sử")
    void deleteAndClearHistory() {
        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));

        searchSuggestionService.deleteSearchHistoryItem(100L, 15L);
        verify(searchHistoryRepository).deleteByIdAndCandidate_Id(15L, 1L);

        searchSuggestionService.clearSearchHistory(100L);
        verify(searchHistoryRepository).deleteByCandidate_Id(1L);
    }

    @Test
    @DisplayName("Lấy gợi ý: Tự động dọn dẹp lịch sử quá 7 ngày và chỉ lấy tối đa 5 bản ghi gần nhất")
    void getSuggestions_cleansUpOlderThan7Days_returnsTop5() {
        CandidateSearchHistory item1 = CandidateSearchHistory.builder().id(1L).keyword("Java").searchedAt(LocalDateTime.now()).build();
        CandidateSearchHistory item2 = CandidateSearchHistory.builder().id(2L).keyword("Spring").searchedAt(LocalDateTime.now()).build();
        when(searchHistoryRepository.findTop5ByCandidate_IdOrderBySearchedAtDesc(1L)).thenReturn(List.of(item1, item2));

        SearchSuggestionResponse response = searchSuggestionService.getSuggestions(1L);

        verify(searchHistoryRepository).deleteOlderThanByCandidateId(eq(1L), any(LocalDateTime.class));
        verify(searchHistoryRepository).findTop5ByCandidate_IdOrderBySearchedAtDesc(1L);
        assertThat(response.getRecentSearches()).hasSize(2);
    }

    @Test
    @DisplayName("Dọn dẹp định kỳ: Xóa toàn bộ lịch sử tìm kiếm quá 7 ngày trên toàn hệ thống")
    void purgeExpiredHistory_success() {
        when(searchHistoryRepository.deleteAllOlderThan(any(LocalDateTime.class))).thenReturn(15);

        int deleted = searchSuggestionService.purgeExpiredHistory();

        assertThat(deleted).isEqualTo(15);
        verify(searchHistoryRepository).deleteAllOlderThan(any(LocalDateTime.class));
    }
}
