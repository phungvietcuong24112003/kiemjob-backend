package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.kiemjob.backend.dto.recommendation.SearchSuggestionResponse;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateJobInteraction;
import com.kiemjob.backend.entity.CandidateSearchHistory;
import com.kiemjob.backend.entity.Cv;
import com.kiemjob.backend.entity.CvAnalysis;
import com.kiemjob.backend.repository.CandidateJobInteractionRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.CandidateSearchHistoryRepository;
import com.kiemjob.backend.repository.CvAnalysisRepository;
import com.kiemjob.backend.repository.CvRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobsCategoryRepository;
import com.kiemjob.backend.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class SearchSuggestionService {

    public static final int MAX_SEARCH_HISTORY = 5;
    private static final int RECENT_SEARCHES_DISPLAY_LIMIT = 5;
    public static final int SEARCH_HISTORY_EXPIRY_DAYS = 7;
    private static final int TRENDING_SEARCHES_LIMIT = 8;
    private static final int PERSONALIZED_KEYWORDS_LIMIT = 6;
    private static final int AUTOCOMPLETE_LIMIT = 8;

    private final CandidateSearchHistoryRepository searchHistoryRepository;
    private final CandidateJobInteractionRepository interactionRepository;
    private final CandidateRepository candidateRepository;
    private final CvRepository cvRepository;
    private final CvAnalysisRepository cvAnalysisRepository;
    private final JobPostRepository jobPostRepository;
    private final SkillRepository skillRepository;
    private final JobsCategoryRepository jobsCategoryRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kiemjob.backend.service.search.SearchTaxonomyService searchTaxonomyService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kiemjob.backend.service.redis.RedisService redisService;

    @Transactional
    public SearchSuggestionResponse getSuggestions(Long candidateId) {
        List<SearchSuggestionResponse.SearchHistoryItem> recentSearches = new ArrayList<>();
        List<String> personalizedKeywords = new ArrayList<>();

        if (candidateId != null) {
            // Tự động xóa các mục lịch sử tìm kiếm đã quá 7 ngày (1 tuần)
            LocalDateTime cutoff = LocalDateTime.now().minusDays(SEARCH_HISTORY_EXPIRY_DAYS);
            searchHistoryRepository.deleteOlderThanByCandidateId(candidateId, cutoff);

            // 1. Lấy tối đa 5 lịch sử tìm kiếm gần đây nhất của ứng viên
            List<CandidateSearchHistory> historyList = searchHistoryRepository
                    .findTop5ByCandidate_IdOrderBySearchedAtDesc(candidateId);
            for (CandidateSearchHistory item : historyList) {
                recentSearches.add(SearchSuggestionResponse.SearchHistoryItem.builder()
                        .id(item.getId())
                        .keyword(item.getKeyword())
                        .searchedAt(item.getSearchedAt())
                        .build());
            }

            // 2. Từ khóa đề xuất cá nhân hóa dựa trên CV và lịch sử tương tác
            personalizedKeywords = extractPersonalizedKeywords(candidateId);
        }

        // 3. Từ khóa xu hướng (Trending / Phổ biến)
        List<String> trendingKeywords = getTrendingKeywords();

        return SearchSuggestionResponse.builder()
                .recentSearches(recentSearches)
                .personalizedKeywords(personalizedKeywords)
                .trendingKeywords(trendingKeywords)
                .build();
    }

    public void saveSearchKeyword(Long accountId, String rawKeyword) {
        if (rawKeyword == null || rawKeyword.trim().length() < 2) {
            return;
        }

        Candidate candidate = candidateRepository.findByAccountId(accountId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng viên của tài khoản này"));

        String normalized = rawKeyword.trim().replaceAll("\\s+", " ");

        // 1. Khóa hàng Candidate để serialize các thao tác cập nhật lịch sử của cùng 1 ứng viên
        candidateRepository.findByIdForUpdate(candidate.getId());

        // Dọn dẹp các mục đã quá 7 ngày (1 tuần) trước khi tính toán số lượng
        LocalDateTime cutoff = LocalDateTime.now().minusDays(SEARCH_HISTORY_EXPIRY_DAYS);
        searchHistoryRepository.deleteOlderThanByCandidateId(candidate.getId(), cutoff);

        // 2. Atomic UPSERT vào PostgreSQL
        searchHistoryRepository.upsertKeyword(candidate.getId(), normalized, LocalDateTime.now());

        // 3. Kiểm tra giới hạn: Chỉ tối đa 5 bản ghi. Đến cái thứ 6 tự động xóa cái cũ nhất
        long count = searchHistoryRepository.countByCandidate_Id(candidate.getId());
        if (count > MAX_SEARCH_HISTORY) {
            int deleteCount = (int) (count - MAX_SEARCH_HISTORY);
            searchHistoryRepository.deleteOldestByCandidateId(candidate.getId(), deleteCount);
            log.debug("Đã dọn dẹp {} bản ghi tìm kiếm cũ vượt quá giới hạn {} của ứng viên ID {}", deleteCount, MAX_SEARCH_HISTORY, candidate.getId());
        }
        evictRecommendationCache(accountId);
    }

    private void evictRecommendationCache(Long accountId) {
        if (redisService == null || accountId == null) return;
        redisService.delete(List.of(
                "rec:jobs:" + accountId + ":p0:s30",
                "rec:jobs:" + accountId + ":p0:s10",
                "rec:jobs:" + accountId + ":p0:s6"
        ));
    }

    /**
     * Dọn dẹp định kỳ toàn bộ lịch sử tìm kiếm trên hệ thống đã quá 7 ngày
     */
    public int purgeExpiredHistory() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(SEARCH_HISTORY_EXPIRY_DAYS);
        int deleted = searchHistoryRepository.deleteAllOlderThan(cutoff);
        if (deleted > 0) {
            log.info("Dọn dẹp lịch sử tìm kiếm: Đã xóa {} bản ghi quá {} ngày", deleted, SEARCH_HISTORY_EXPIRY_DAYS);
        }
        return deleted;
    }

    public void deleteSearchHistoryItem(Long accountId, Long historyId) {
        Candidate candidate = candidateRepository.findByAccountId(accountId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng viên của tài khoản này"));

        searchHistoryRepository.deleteByIdAndCandidate_Id(historyId, candidate.getId());
    }

    public void clearSearchHistory(Long accountId) {
        Candidate candidate = candidateRepository.findByAccountId(accountId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng viên của tài khoản này"));

        searchHistoryRepository.deleteByCandidate_Id(candidate.getId());
    }

    @Transactional(readOnly = true)
    public List<String> getAutocompleteSuggestions(String query) {
        if (query == null || query.trim().length() < 2) {
            return List.of();
        }

        String cleanQuery = query.trim().toLowerCase(Locale.ROOT);
        Set<String> resultSet = new LinkedHashSet<>();

        // 0. Gợi ý từ Từ điển Ngành nghề / Chức danh (hỗ trợ không dấu và viết liền)
        if (searchTaxonomyService != null) {
            for (String label : searchTaxonomyService.findAutocompleteSuggestions(query, 4)) {
                resultSet.add(label);
                if (resultSet.size() >= AUTOCOMPLETE_LIMIT) break;
            }
        }

        // 1. Khớp từ tiêu đề công việc đang mở
        if (resultSet.size() < AUTOCOMPLETE_LIMIT) {
            List<String> titles = jobPostRepository.findDistinctTitlesMatching(cleanQuery, 5);
            for (String title : titles) {
                if (title != null && !title.isBlank()) {
                    resultSet.add(title.trim());
                }
                if (resultSet.size() >= AUTOCOMPLETE_LIMIT) break;
            }
        }

        // 2. Khớp từ kỹ năng
        if (resultSet.size() < AUTOCOMPLETE_LIMIT) {
            List<String> skills = skillRepository.findNamesMatching(cleanQuery, 4);
            for (String skill : skills) {
                if (skill != null && !skill.isBlank()) {
                    resultSet.add(skill.trim());
                }
                if (resultSet.size() >= AUTOCOMPLETE_LIMIT) break;
            }
        }

        // 3. Khớp từ danh mục nghề nghiệp
        if (resultSet.size() < AUTOCOMPLETE_LIMIT) {
            List<String> categories = jobsCategoryRepository.findNamesMatching(cleanQuery, 3);
            for (String category : categories) {
                if (category != null && !category.isBlank()) {
                    resultSet.add(category.trim());
                }
                if (resultSet.size() >= AUTOCOMPLETE_LIMIT) break;
            }
        }

        return new ArrayList<>(resultSet);
    }

    private List<String> extractPersonalizedKeywords(Long candidateId) {
        Set<String> keywords = new LinkedHashSet<>();

        // 1. Trích xuất từ CV mới nhất có kết quả phân tích AI
        List<Cv> cvs = cvRepository.findByCandidate_IdOrderByIdDesc(candidateId);
        for (Cv cv : cvs) {
            Optional<CvAnalysis> analysisOpt = cvAnalysisRepository.findByCv_Id(cv.getId());
            if (analysisOpt.isPresent()) {
                CvAnalysis analysis = analysisOpt.get();
                if ("completed".equalsIgnoreCase(analysis.getAnalysisStatus()) && analysis.getParsedData() != null) {
                    JsonNode searchProfile = analysis.getParsedData().path("searchProfile");
                    JsonNode jobTitles = searchProfile.path("jobTitles");
                    if (jobTitles.isArray()) {
                        for (JsonNode item : jobTitles) {
                            String text = item.asText();
                            if (text != null && !text.isBlank()) {
                                keywords.add(text.trim());
                            }
                            if (keywords.size() >= PERSONALIZED_KEYWORDS_LIMIT) break;
                        }
                    }

                    if (keywords.size() < PERSONALIZED_KEYWORDS_LIMIT) {
                        JsonNode skills = searchProfile.path("skills");
                        if (skills.isArray()) {
                            for (JsonNode item : skills) {
                                String text = item.asText();
                                if (text != null && !text.isBlank()) {
                                    keywords.add(text.trim());
                                }
                                if (keywords.size() >= PERSONALIZED_KEYWORDS_LIMIT) break;
                            }
                        }
                    }
                    break; // Ưu tiên CV đầu tiên đã phân tích xong
                }
            }
        }

        // 2. Trích xuất từ các tương tác gần đây nếu chưa đủ từ khóa
        if (keywords.size() < PERSONALIZED_KEYWORDS_LIMIT) {
            List<CandidateJobInteraction> interactions = interactionRepository
                    .findTop50ByCandidate_IdOrderByCreatedAtDesc(candidateId);
            for (CandidateJobInteraction interaction : interactions) {
                if (interaction.getJobPost() != null) {
                    if (interaction.getJobPost().getCategory() != null) {
                        String catName = interaction.getJobPost().getCategory().getName();
                        if (catName != null && !catName.isBlank()) {
                            keywords.add(catName.trim());
                        }
                    }
                }
                if (keywords.size() >= PERSONALIZED_KEYWORDS_LIMIT) break;
            }
        }

        return new ArrayList<>(keywords);
    }

    private List<String> getTrendingKeywords() {
        LocalDateTime since30Days = LocalDateTime.now().minusDays(30);
        List<String> trending = searchHistoryRepository.findTrendingKeywords(since30Days, TRENDING_SEARCHES_LIMIT);

        Set<String> result = new LinkedHashSet<>(trending);

        // Nếu ít hơn 4 từ khóa trending thực tế, bổ sung các danh mục nghề nghiệp phổ biến
        if (result.size() < 4) {
            List<String> topCategories = jobsCategoryRepository.findAllByOrderByNameAsc()
                    .stream()
                    .map(c -> c.getName())
                    .filter(name -> name != null && !name.isBlank())
                    .limit(6)
                    .toList();
            result.addAll(topCategories);
        }

        return result.stream().limit(TRENDING_SEARCHES_LIMIT).toList();
    }
}
