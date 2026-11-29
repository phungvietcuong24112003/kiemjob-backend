package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.cvsearch.CvSearchRequest;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse.CvSearchResult;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse.SearchFilters;
import com.kiemjob.backend.service.ai.PythonMatchingClient;
import com.kiemjob.backend.service.cvparser.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Service tìm kiếm CV có cấu trúc và xếp hạng bằng Rule-based Engine trong Spring Boot.
 *
 * KIẾN TRÚC TỐI ƯU HÓA:
 * Tầng 1: Nhận diện tiêu chí từ câu hỏi tự nhiên bằng Regex & Dictionaries (Skill, Title, Location, Edu, Exp)
 *         kết hợp hợp nhất với các bộ lọc có cấu trúc gửi lên từ NTD.
 * Tầng 2: SQL Filter JSONB trên PostgreSQL tận dụng GIN index trên parsed_data->'searchProfile'->'skills'.
 * Tầng 3: In-memory Weighted Re-ranking tính điểm khớp chính xác từng CV qua WeightedMatchingService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CvSearchService {

    private static final long CACHE_TTL_MS = 5 * 60 * 1000L; // 5 phút
    private static final int MIN_RESULTS_THRESHOLD = 5;
    public static final int MAX_RANDOM_RESULTS = 10;

    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;

    @Autowired(required = false)
    private PythonMatchingClient pythonMatchingClient;

    // Chỉ cache kết quả phân tích câu chat từ AI (tính xác định), KHÔNG cache danh sách 10 CV ngẫu nhiên
    private final ConcurrentHashMap<String, CachedParseEntry> parseCache = new ConcurrentHashMap<>();

    private record CachedParseEntry(PythonMatchingClient.QueryParseOutcome outcome, long timestamp) {}

    record CandidateProfile(
            Long cvId,
            Long candidateId,
            String fullName,
            String headline,
            String avatarUrl,
            String province,
            String parsedDataJson,
            String summary,
            BigDecimal qualityScore
    ) {}

    /**
     * Phương thức tìm kiếm cũ (nhận query và size) để đảm bảo tương thích ngược.
     */
    public CvSearchResponse search(String query, int size) {
        return search(CvSearchRequest.builder()
                .query(query)
                .size(size)
                .build());
    }

    /**
     * Phương thức tìm kiếm chính: nhận CvSearchRequest chứa câu tìm kiếm và các bộ lọc có cấu trúc.
     */
    public CvSearchResponse search(CvSearchRequest request) {
        long startTime = System.currentTimeMillis();

        int maxResults = request.getSize() != null
                ? Math.max(1, Math.min(MAX_RANDOM_RESULTS, request.getSize()))
                : MAX_RANDOM_RESULTS;
        String rawQuery = request.getQuery() != null ? request.getQuery().trim() : "";

        // Tầng 1: Phân tích câu chat bằng AI Service (hoặc fallback minh bạch nếu AI lỗi/timeout)
        String parseSource = "STRUCTURED";
        String noticeMessage = null;
        SearchFilters filters;

        if (!rawQuery.isBlank() && pythonMatchingClient != null) {
            PythonMatchingClient.QueryParseOutcome outcome = parseWithCache(rawQuery);
            if ("AI".equals(outcome.source()) && outcome.data() != null) {
                PythonMatchingClient.ParsedQueryData ai = outcome.data();
                if (ai.needsClarification() || "CLARIFY_NEEDED".equalsIgnoreCase(ai.intent())) {
                    SearchFilters clarifyFilters = toSearchFilters(ai);
                    return CvSearchResponse.builder()
                            .parsedFilters(clarifyFilters)
                            .results(List.of())
                            .totalFound(0)
                            .searchTimeMs(System.currentTimeMillis() - startTime)
                            .parseSource("CLARIFY_NEEDED")
                            .needsClarification(true)
                            .clarificationMessage(ai.clarificationMessage() != null
                                    ? ai.clarificationMessage()
                                    : "Vui lòng mô tả rõ hơn vị trí, kỹ năng hoặc địa điểm ứng viên cần tìm.")
                            .build();
                }
                parseSource = "AI";
                filters = mergeStructuredOverrides(toSearchFilters(ai), request);
                if (ai.workLocation() != null && ai.candidateLocation() == null) {
                    noticeMessage = "Đã ghi nhận địa điểm làm việc mong muốn (" + ai.workLocation()
                            + "), tuy nhiên dữ liệu hồ sơ hiện tại chỉ hỗ trợ lọc theo tỉnh/thành nơi ứng viên đang sinh sống.";
                }
            } else {
                parseSource = outcome.source() != null ? outcome.source() : "JAVA_FALLBACK_ERROR";
                filters = buildCombinedFilters(rawQuery, request);
                if (isEmptyFilters(filters)) {
                    return CvSearchResponse.builder()
                            .parsedFilters(filters)
                            .results(List.of())
                            .totalFound(0)
                            .searchTimeMs(System.currentTimeMillis() - startTime)
                            .parseSource(parseSource)
                            .needsClarification(true)
                            .clarificationMessage("Hệ thống AI tạm thời gián đoạn và yêu cầu hiện tại chưa đủ từ khóa rõ ràng để bộ phân tích dự phòng xử lý. Vui lòng nêu rõ vị trí hoặc kỹ năng cụ thể.")
                            .noticeMessage("Đang sử dụng bộ phân tích dự phòng (" + parseSource + ").")
                            .build();
                }
                noticeMessage = "AI phân tích câu chat tạm thời gián đoạn (" + parseSource
                        + "), đang dùng bộ phân tích từ khóa dự phòng (chưa hỗ trợ đầy đủ tổ hợp AND/OR phức tạp).";
            }
        } else {
            filters = buildCombinedFilters(rawQuery, request);
        }

        boolean emptyFilters = isEmptyFilters(filters);

        // Tầng 2: Lọc SQL trên PostgreSQL (không giới hạn cứng 1000, không cache kết quả ngẫu nhiên)
        List<CandidateProfile> candidates = emptyFilters
                ? fetchRandomPublicCandidates(maxResults)
                : filterCandidates(filters, !"AI".equals(parseSource));
        int totalFound = candidates.size();

        CvSearchResponse response;
        if (candidates.isEmpty()) {
            response = CvSearchResponse.builder()
                    .parsedFilters(filters)
                    .results(List.of())
                    .totalFound(0)
                    .searchTimeMs(System.currentTimeMillis() - startTime)
                    .parseSource(parseSource)
                    .noticeMessage(noticeMessage)
                    .build();
        } else {
            // Tầng 3: Kiểm tra điều kiện bắt buộc (AND/OR), lọc ngưỡng liên quan & chọn ngẫu nhiên tối đa 10 CV
            List<CvSearchResult> qualified = rankCandidatesAll(filters, request.getJobTitle(), candidates, !emptyFilters);
            totalFound = qualified.size();

            List<CvSearchResult> selected;
            if (!emptyFilters && qualified.size() > maxResults) {
                List<CvSearchResult> shuffled = new ArrayList<>(qualified);
                Collections.shuffle(shuffled);
                selected = new ArrayList<>(shuffled.subList(0, maxResults));
                selected.sort(Comparator.comparingInt(CvSearchResult::getMatchScore).reversed()
                        .thenComparing(Comparator.comparing(CvSearchResult::getQualityScore, Comparator.nullsLast(Comparator.reverseOrder()))));
            } else {
                selected = qualified.size() > maxResults
                        ? new ArrayList<>(qualified.subList(0, maxResults))
                        : qualified;
            }

            response = CvSearchResponse.builder()
                    .parsedFilters(filters)
                    .results(selected)
                    .totalFound(totalFound)
                    .searchTimeMs(System.currentTimeMillis() - startTime)
                    .parseSource(parseSource)
                    .noticeMessage(noticeMessage)
                    .build();
        }

        log.info("CV Search hoàn thành: source={}, totalMatched={}, returned={}, time={}ms",
                parseSource, totalFound, response.getResults().size(), response.getSearchTimeMs());

        return response;
    }

    private PythonMatchingClient.QueryParseOutcome parseWithCache(String rawQuery) {
        String key = rawQuery.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        CachedParseEntry cached = parseCache.get(key);
        if (cached != null && (System.currentTimeMillis() - cached.timestamp()) < CACHE_TTL_MS) {
            return cached.outcome();
        }
        PythonMatchingClient.QueryParseOutcome outcome = pythonMatchingClient.parseSearchQuery(rawQuery);
        if ("AI".equals(outcome.source()) && outcome.data() != null) {
            parseCache.put(key, new CachedParseEntry(outcome, System.currentTimeMillis()));
        }
        return outcome;
    }

    private SearchFilters toSearchFilters(PythonMatchingClient.ParsedQueryData ai) {
        List<CvSearchResponse.SkillGroup> groups = new ArrayList<>();
        Set<String> flatRequired = new LinkedHashSet<>();
        if (ai.requiredSkillGroups() != null) {
            for (PythonMatchingClient.ParsedSkillGroup g : ai.requiredSkillGroups()) {
                if (g.skills() != null && !g.skills().isEmpty()) {
                    groups.add(CvSearchResponse.SkillGroup.builder()
                            .operator(g.operator())
                            .skills(g.skills())
                            .build());
                    flatRequired.addAll(g.skills());
                }
            }
        }
        List<String> titles = new ArrayList<>();
        if (ai.jobTitle() != null && !ai.jobTitle().isBlank()) {
            titles.add(ai.jobTitle().trim());
        } else if (ai.extractedRolePhrases() != null) {
            titles.addAll(ai.extractedRolePhrases());
        }

        return SearchFilters.builder()
                .industry(ai.industry())
                .titles(titles)
                .skills(new ArrayList<>(flatRequired))
                .requiredSkillGroups(groups)
                .preferredSkills(ai.preferredSkills() != null ? ai.preferredSkills() : List.of())
                .minYears(ai.minYears())
                .educationLevel(ai.educationLevel())
                // Chỉ dùng candidateLocation để lọc địa chỉ ứng viên; tuyệt đối không dùng workLocation
                .location(ai.candidateLocation())
                .candidateLocation(ai.candidateLocation())
                .workLocation(ai.workLocation())
                .requestedCount(ai.requestedCount())
                .keywords(List.of())
                .build();
    }

    private SearchFilters mergeStructuredOverrides(SearchFilters aiFilters, CvSearchRequest request) {
        if (request.getJobTitle() != null && !request.getJobTitle().isBlank()) {
            aiFilters.setTitles(List.of(request.getJobTitle().trim()));
        }
        if (request.getMinYears() != null) {
            aiFilters.setMinYears(request.getMinYears());
        }
        if (request.getLocation() != null && !request.getLocation().isBlank()) {
            aiFilters.setLocation(request.getLocation().trim());
            aiFilters.setCandidateLocation(request.getLocation().trim());
        }
        if (request.getIndustry() != null && !request.getIndustry().isBlank()) {
            aiFilters.setIndustry(request.getIndustry().trim());
        }
        return aiFilters;
    }

    // ============================================================
    // TẦNG 1: Xây dựng bộ lọc tổng hợp (Rule-based)
    // ============================================================

    public SearchFilters parseQuery(String query) {
        if (query == null || query.isBlank()) {
            return SearchFilters.builder().build();
        }

        String clean = query.trim();
        List<String> extractedSkills = SkillDictionary.extractSkills(clean);
        List<String> extractedTitles = JobTitleParser.extractJobTitles(clean);
        String extractedLocation = ProfileMetadataParser.extractLocation(clean);
        String detectedIndustry = ProfileMetadataParser.detectIndustry(extractedSkills, extractedTitles);
        String detectedEducation = EducationParser.parseEducation(clean);

        // Regex bóc tách số năm kinh nghiệm: ví dụ "3 năm", "2+ năm", "5 years", "tối thiểu 2 năm"
        Double minYears = null;
        Pattern pattern = Pattern.compile("(?i)(?:tối\\s*thiểu|trên|từ|hơn|ít\\s*nhất)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:\\+)?\\s*(?:năm|year|yoe)");
        Matcher matcher = pattern.matcher(clean);
        if (matcher.find()) {
            try {
                minYears = Double.parseDouble(matcher.group(1));
            } catch (NumberFormatException ignored) {}
        }

        return SearchFilters.builder()
                .industry("Tổng hợp".equalsIgnoreCase(detectedIndustry) ? null : detectedIndustry)
                .titles(extractedTitles)
                .skills(extractedSkills)
                .minYears(minYears)
                .educationLevel("khac".equals(detectedEducation) ? null : detectedEducation)
                .location(extractedLocation)
                .keywords(List.of())
                .build();
    }

    private SearchFilters buildCombinedFilters(String query, CvSearchRequest request) {
        SearchFilters fromQuery = parseQuery(query);

        SearchFilters.SearchFiltersBuilder builder = SearchFilters.builder();

        // Gộp kỹ năng: ưu tiên kỹ năng từ request, bổ sung từ query nếu có
        Set<String> mergedSkills = new LinkedHashSet<>();
        if (request.getSkills() != null && !request.getSkills().isEmpty()) {
            mergedSkills.addAll(SkillDictionary.normalizeSkills(request.getSkills()));
        }
        if (fromQuery.getSkills() != null) {
            mergedSkills.addAll(fromQuery.getSkills());
        }
        builder.skills(new ArrayList<>(mergedSkills));

        // Chức danh vị trí
        List<String> titles = new ArrayList<>();
        if (request.getJobTitle() != null && !request.getJobTitle().isBlank()) {
            titles.add(request.getJobTitle().trim());
        } else if (fromQuery.getTitles() != null && !fromQuery.getTitles().isEmpty()) {
            titles.addAll(fromQuery.getTitles());
        }
        builder.titles(titles);

        // Năm kinh nghiệm tối thiểu
        Double minYears = request.getMinYears() != null ? request.getMinYears() : fromQuery.getMinYears();
        builder.minYears(minYears);

        // Học vấn
        String educationLevel = request.getEducationLevel() != null && !request.getEducationLevel().isBlank()
                ? request.getEducationLevel().trim() : fromQuery.getEducationLevel();
        builder.educationLevel(educationLevel);

        // Địa điểm
        String location = request.getLocation() != null && !request.getLocation().isBlank()
                ? request.getLocation().trim() : fromQuery.getLocation();
        builder.location(location);

        // Ngành nghề
        String industry = request.getIndustry() != null && !request.getIndustry().isBlank()
                ? request.getIndustry().trim() : fromQuery.getIndustry();
        builder.industry(industry);

        builder.keywords(fromQuery.getKeywords());
        return builder.build();
    }

    private boolean isEmptyFilters(SearchFilters filters) {
        if (filters == null) return true;
        return (filters.getIndustry() == null || filters.getIndustry().isBlank())
                && (filters.getTitles() == null || filters.getTitles().isEmpty())
                && (filters.getSkills() == null || filters.getSkills().isEmpty())
                && filters.getMinYears() == null
                && (filters.getEducationLevel() == null || filters.getEducationLevel().isBlank())
                && (filters.getLocation() == null || filters.getLocation().isBlank())
                && (filters.getKeywords() == null || filters.getKeywords().isEmpty());
    }

    @SuppressWarnings("unchecked")
    private List<CandidateProfile> fetchRandomPublicCandidates(int limit) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        String sql = "SELECT ca.cv_id, c.id as candidate_id, c.fullname, c.headline, c.avatarurl, " +
                "p.name as province_name, " +
                "CAST(ca.parsed_data AS text) as parsed_data_json, " +
                "ca.summary, ca.quality_score " +
                "FROM cv_analysis ca " +
                "JOIN cvs cv ON cv.id = ca.cv_id " +
                "JOIN candidates c ON c.id = cv.candidate_id " +
                "LEFT JOIN provinces p ON p.id = c.province_id " +
                "WHERE cv.is_public = true " +
                "AND ca.analysis_status = 'completed' " +
                "AND ca.parsed_data IS NOT NULL " +
                "ORDER BY RANDOM() " +
                "LIMIT :limit";

        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("limit", safeLimit);
        List<Object[]> rows = query.getResultList();
        List<CandidateProfile> candidates = new ArrayList<>();
        for (Object[] row : rows) {
            candidates.add(new CandidateProfile(
                    toLong(row[0]),
                    toLong(row[1]),
                    toStr(row[2]),
                    toStr(row[3]),
                    toStr(row[4]),
                    toStr(row[5]),
                    toStr(row[6]),
                    toStr(row[7]),
                    toBigDecimal(row[8])
            ));
        }
        return candidates;
    }

    // ============================================================
    // TẦNG 2: Lọc SQL trên PostgreSQL (JSONB + GIN index)
    // ============================================================

    List<CandidateProfile> filterCandidates(SearchFilters filters) {
        return filterCandidates(filters, true);
    }

    List<CandidateProfile> filterCandidates(SearchFilters filters, boolean filterBySqlSkillsAndTitles) {
        List<CandidateProfile> results = executeFilter(filters, true, true, filterBySqlSkillsAndTitles);

        // Chiến lược nới lỏng nếu quá ít kết quả: bỏ location -> bỏ minYears
        if (results.size() < MIN_RESULTS_THRESHOLD && filters.getLocation() != null) {
            SearchFilters relaxed1 = SearchFilters.builder()
                    .industry(filters.getIndustry())
                    .titles(filters.getTitles())
                    .skills(filters.getSkills())
                    .requiredSkillGroups(filters.getRequiredSkillGroups())
                    .preferredSkills(filters.getPreferredSkills())
                    .minYears(filters.getMinYears())
                    .educationLevel(filters.getEducationLevel())
                    .location(null)
                    .build();
            results = executeFilter(relaxed1, true, false, filterBySqlSkillsAndTitles);
        }

        if (results.size() < MIN_RESULTS_THRESHOLD && filters.getMinYears() != null) {
            SearchFilters relaxed2 = SearchFilters.builder()
                    .industry(filters.getIndustry())
                    .titles(filters.getTitles())
                    .skills(filters.getSkills())
                    .requiredSkillGroups(filters.getRequiredSkillGroups())
                    .preferredSkills(filters.getPreferredSkills())
                    .minYears(null)
                    .educationLevel(filters.getEducationLevel())
                    .location(null)
                    .build();
            results = executeFilter(relaxed2, false, false, filterBySqlSkillsAndTitles);
        }

        return results;
    }

    @SuppressWarnings("unchecked")
    private List<CandidateProfile> executeFilter(
            SearchFilters filters,
            boolean useYears,
            boolean useLocation,
            boolean filterBySqlSkillsAndTitles
    ) {
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ca.cv_id, c.id as candidate_id, c.fullname, c.headline, c.avatarurl, ");
        sql.append("p.name as province_name, ");
        sql.append("CAST(ca.parsed_data AS text) as parsed_data_json, ");
        sql.append("ca.summary, ca.quality_score ");
        sql.append("FROM cv_analysis ca ");
        sql.append("JOIN cvs cv ON cv.id = ca.cv_id ");
        sql.append("JOIN candidates c ON c.id = cv.candidate_id ");
        sql.append("LEFT JOIN provinces p ON p.id = c.province_id ");
        sql.append("WHERE cv.is_public = true ");
        sql.append("AND ca.analysis_status = 'completed' ");
        sql.append("AND ca.parsed_data IS NOT NULL ");

        Map<String, Object> params = new HashMap<>();
        int paramIdx = 0;

        // 1. Min years
        if (useYears && filters.getMinYears() != null) {
            String param = "minYears" + (paramIdx++);
            sql.append("AND (ca.parsed_data->'searchProfile'->>'yearsExperience')::numeric >= :").append(param).append(" ");
            params.put(param, filters.getMinYears());
        }

        // 2. Location
        if (useLocation && filters.getLocation() != null && !filters.getLocation().isBlank()) {
            String param = "location" + (paramIdx++);
            sql.append("AND (LOWER(ca.parsed_data->'searchProfile'->>'location') LIKE LOWER(:").append(param).append(") ")
               .append("OR LOWER(p.name) LIKE LOWER(:").append(param).append(")) ");
            params.put(param, "%" + filters.getLocation().trim() + "%");
        }

        // 3. Industry: Không lọc cứng bằng SQL LIKE trên searchProfile->>'industry'
        // vì nhiều CV đã phân tích có industry = null hoặc cách đặt tên khác.
        // Ngành nghề sẽ được chấm điểm & lọc ngữ nghĩa ở Tầng 3 (AI Industry Matcher + Fallback).

        // 4. Skills (chỉ lọc SQL khi không dùng AI AND/OR groups, tránh bỏ sót kỹ năng trong summary hoặc ngoài từ điển)
        boolean hasSkillGroups = filters.getRequiredSkillGroups() != null && !filters.getRequiredSkillGroups().isEmpty();
        if (filterBySqlSkillsAndTitles && !hasSkillGroups && filters.getSkills() != null && !filters.getSkills().isEmpty()) {
            List<String> lowerSkills = filters.getSkills().stream()
                    .map(String::toLowerCase)
                    .filter(s -> !s.isBlank())
                    .distinct()
                    .limit(20)
                    .toList();
            if (!lowerSkills.isEmpty()) {
                String param = "skills" + (paramIdx++);
                sql.append("AND EXISTS (")
                   .append("SELECT 1 FROM jsonb_array_elements_text(ca.parsed_data->'searchProfile'->'skills') AS skill ")
                   .append("WHERE LOWER(skill) = ANY(:").append(param).append(")")
                   .append(") ");
                params.put(param, lowerSkills.toArray(new String[0]));
            }
        }

        // 5. Job Titles (khi dùng AI Chat Search, bỏ lọc SQL cứng để hỗ trợ chức danh tương đương Việt/Anh ở Tầng 3)
        if (filterBySqlSkillsAndTitles && filters.getTitles() != null && !filters.getTitles().isEmpty()) {
            List<String> titles = filters.getTitles().stream()
                    .filter(t -> t != null && !t.isBlank())
                    .limit(10)
                    .toList();
            if (!titles.isEmpty()) {
                StringBuilder titleCondition = new StringBuilder("AND (");
                for (int i = 0; i < titles.size(); i++) {
                    if (i > 0) titleCondition.append(" OR ");
                    String param = "title" + (paramIdx++);
                    titleCondition.append("EXISTS (")
                            .append("SELECT 1 FROM jsonb_array_elements_text(ca.parsed_data->'searchProfile'->'jobTitles') AS jt ")
                            .append("WHERE LOWER(jt) LIKE LOWER(:").append(param).append(")")
                            .append(") OR LOWER(c.headline) LIKE LOWER(:").append(param).append(") ")
                            .append("OR LOWER(cv.title) LIKE LOWER(:").append(param).append(")");
                    params.put(param, "%" + titles.get(i).trim() + "%");
                }
                titleCondition.append(") ");
                sql.append(titleCondition);
            }
        }

        // 6. Education Level
        if (filters.getEducationLevel() != null && !filters.getEducationLevel().isBlank()) {
            String param = "eduLevel" + (paramIdx++);
            sql.append("AND ca.parsed_data->'searchProfile'->>'educationLevel' = :").append(param).append(" ");
            params.put(param, filters.getEducationLevel().trim());
        }

        sql.append("ORDER BY RANDOM()");

        Query query = entityManager.createNativeQuery(sql.toString());
        params.forEach(query::setParameter);

        List<Object[]> rows = query.getResultList();
        List<CandidateProfile> candidates = new ArrayList<>();
        for (Object[] row : rows) {
            candidates.add(new CandidateProfile(
                    toLong(row[0]),
                    toLong(row[1]),
                    toStr(row[2]),
                    toStr(row[3]),
                    toStr(row[4]),
                    toStr(row[5]),
                    toStr(row[6]),
                    toStr(row[7]),
                    toBigDecimal(row[8])
            ));
        }
        return candidates;
    }

    // ============================================================
    // TẦNG 3: In-Memory Re-Ranking (AI Industry Matcher + WeightedMatchingService)
    // ============================================================

    private static final int INDUSTRY_MATCH_THRESHOLD = 35;

    private record ExtractedProfile(
            CandidateProfile cp,
            List<String> skills,
            Double years,
            String edu,
            List<String> titles,
            String seniority,
            String location
    ) {}

    private List<CvSearchResult> rankCandidatesAll(
            SearchFilters filters,
            String explicitJobTitle,
            List<CandidateProfile> candidates,
            boolean sortResults
    ) {
        String targetTitle = explicitJobTitle != null && !explicitJobTitle.isBlank()
                ? explicitJobTitle
                : (filters.getTitles() != null && !filters.getTitles().isEmpty() ? filters.getTitles().get(0) : null);

        List<ExtractedProfile> extracted = new ArrayList<>(candidates.size());
        for (CandidateProfile cp : candidates) {
            List<String> candSkills = new ArrayList<>();
            Double candYears = null;
            String candEdu = null;
            List<String> candTitles = new ArrayList<>();
            String candSeniority = null;
            String candLoc = cp.province();

            if (cp.parsedDataJson() != null) {
                try {
                    JsonNode sp = objectMapper.readTree(cp.parsedDataJson()).path("searchProfile");
                    if (sp.isObject()) {
                        if (sp.has("yearsExperience") && sp.get("yearsExperience").isNumber()) {
                            candYears = sp.get("yearsExperience").asDouble();
                        }
                        if (sp.has("educationLevel") && sp.get("educationLevel").isTextual()) {
                            candEdu = sp.get("educationLevel").asText();
                        }
                        if (sp.has("seniority") && sp.get("seniority").isTextual()) {
                            candSeniority = sp.get("seniority").asText();
                        }
                        if (sp.has("location") && sp.get("location").isTextual() && candLoc == null) {
                            candLoc = sp.get("location").asText();
                        }
                        if (sp.path("skills").isArray()) {
                            for (JsonNode s : sp.path("skills")) {
                                if (s.isTextual()) candSkills.add(s.asText());
                            }
                        }
                        if (sp.path("jobTitles").isArray()) {
                            for (JsonNode t : sp.path("jobTitles")) {
                                if (t.isTextual()) candTitles.add(t.asText());
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
            extracted.add(new ExtractedProfile(cp, candSkills, candYears, candEdu, candTitles, candSeniority, candLoc));
        }

        // Hard Gate: Kiểm tra độc lập các nhóm kỹ năng bắt buộc AND/OR (không dùng điểm tổng để bù đắp)
        if (filters.getRequiredSkillGroups() != null && !filters.getRequiredSkillGroups().isEmpty()) {
            extracted = extracted.stream()
                    .filter(ep -> matchesRequiredSkillGroups(ep, filters.getRequiredSkillGroups()))
                    .toList();
            if (extracted.isEmpty()) {
                return List.of();
            }
        }

        boolean hasIndustryFilter = filters.getIndustry() != null && !filters.getIndustry().isBlank();
        Map<Long, PythonMatchingClient.IndustryMatchScore> aiIndustryScores = null;
        if (hasIndustryFilter && pythonMatchingClient != null) {
            List<PythonMatchingClient.IndustryMatchCandidate> pyCands = extracted.stream()
                    .map(ep -> new PythonMatchingClient.IndustryMatchCandidate(
                            ep.cp().cvId(),
                            ep.cp().summary(),
                            ep.skills(),
                            ep.titles(),
                            ep.years()
                    ))
                    .toList();
            aiIndustryScores = pythonMatchingClient.searchCvsByIndustry(
                    filters.getIndustry(), pyCands, INDUSTRY_MATCH_THRESHOLD);
        }

        boolean hasStructuredCriteria = (filters.getSkills() != null && !filters.getSkills().isEmpty())
                || (filters.getPreferredSkills() != null && !filters.getPreferredSkills().isEmpty())
                || (filters.getMinYears() != null && filters.getMinYears() > 0)
                || (targetTitle != null && !targetTitle.isBlank())
                || (filters.getEducationLevel() != null && !filters.getEducationLevel().isBlank() && !"khac".equalsIgnoreCase(filters.getEducationLevel()))
                || (filters.getLocation() != null && !filters.getLocation().isBlank());

        List<CvSearchResult> allResults = new ArrayList<>();

        for (ExtractedProfile ep : extracted) {
            CandidateProfile cp = ep.cp();
            int finalScore;
            String finalReason;
            List<String> finalMatchedSkills;

            if (hasIndustryFilter) {
                int indScore;
                String indReason;
                List<String> indMatchedSkills;

                if (aiIndustryScores != null) {
                    PythonMatchingClient.IndustryMatchScore aiScore = aiIndustryScores.get(cp.cvId());
                    if (aiScore == null) {
                        continue; // Không đạt ngưỡng ngành nghề từ Python AI
                    }
                    indScore = aiScore.overallScore();
                    indReason = aiScore.reason();
                    indMatchedSkills = aiScore.matchedSkills();
                } else {
                    // Fallback Java đa ngành khi Python AI service chưa sẵn sàng
                    indScore = ProfileMetadataParser.scoreIndustry(
                            filters.getIndustry(), ep.skills(), ep.titles(), cp.summary(), cp.headline());
                    if (indScore < INDUSTRY_MATCH_THRESHOLD) {
                        continue;
                    }
                    indReason = "Phù hợp ngành " + filters.getIndustry() + " (" + indScore + "/100)";
                    indMatchedSkills = ep.skills();
                }

                if (hasStructuredCriteria) {
                    WeightedMatchingService.MatchResult wm = WeightedMatchingService.calculateMatch(
                            filters.getSkills(),
                            filters.getPreferredSkills(),
                            filters.getMinYears(),
                            targetTitle,
                            filters.getEducationLevel(),
                            filters.getLocation(),
                            ep.skills(),
                            ep.years(),
                            ep.titles(),
                            cp.headline(),
                            ep.edu(),
                            ep.location(),
                            cp.qualityScore()
                    );
                    finalScore = (int) Math.round(0.45 * indScore + 0.55 * wm.matchScore());
                    finalReason = indReason + " | " + wm.reason();
                    finalMatchedSkills = !wm.matchedSkills().isEmpty() ? wm.matchedSkills() : indMatchedSkills;
                } else {
                    finalScore = indScore;
                    finalReason = indReason;
                    finalMatchedSkills = indMatchedSkills;
                }
            } else {
                WeightedMatchingService.MatchResult matchResult = WeightedMatchingService.calculateMatch(
                        filters.getSkills(),
                        filters.getPreferredSkills(),
                        filters.getMinYears(),
                        targetTitle,
                        filters.getEducationLevel(),
                        filters.getLocation(),
                        ep.skills(),
                        ep.years(),
                        ep.titles(),
                        cp.headline(),
                        ep.edu(),
                        ep.location(),
                        cp.qualityScore()
                );
                finalScore = matchResult.matchScore();
                finalReason = matchResult.reason();
                finalMatchedSkills = matchResult.matchedSkills();
            }

            allResults.add(CvSearchResult.builder()
                    .cvId(cp.cvId())
                    .candidateId(cp.candidateId())
                    .fullName(cp.fullName())
                    .headline(cp.headline())
                    .avatarUrl(cp.avatarUrl())
                    .province(cp.province())
                    .yearsExperience(ep.years())
                    .seniority(ep.seniority())
                    .qualityScore(cp.qualityScore())
                    .matchScore(finalScore)
                    .reason(finalReason)
                    .matchedSkills(finalMatchedSkills)
                    .allSkills(ep.skills())
                    .summary(cp.summary())
                    .build());
        }

        // Sắp xếp: matchScore DESC -> qualityScore DESC -> cvId DESC (giữ nguyên thứ tự ngẫu nhiên khi không có bộ lọc)
        if (sortResults) {
            allResults.sort(Comparator.comparingInt(CvSearchResult::getMatchScore).reversed()
                    .thenComparing(Comparator.comparing(CvSearchResult::getQualityScore, Comparator.nullsLast(Comparator.reverseOrder())))
                    .thenComparing(Comparator.comparing(CvSearchResult::getCvId, Comparator.nullsLast(Comparator.reverseOrder()))));
        }

        return allResults;
    }

    private boolean matchesRequiredSkillGroups(ExtractedProfile ep, List<CvSearchResponse.SkillGroup> groups) {
        if (groups == null || groups.isEmpty()) return true;

        Set<String> candSkillsNorm = new HashSet<>();
        if (ep.skills() != null) {
            for (String s : ep.skills()) {
                candSkillsNorm.add(canonicalizeSkillAlias(s));
            }
        }
        StringBuilder textCorpus = new StringBuilder();
        if (ep.cp().summary() != null) textCorpus.append(ep.cp().summary()).append(" ");
        if (ep.cp().headline() != null) textCorpus.append(ep.cp().headline()).append(" ");
        if (ep.titles() != null) textCorpus.append(String.join(" ", ep.titles())).append(" ");
        String lowerCorpus = textCorpus.toString().toLowerCase(Locale.ROOT);

        for (CvSearchResponse.SkillGroup grp : groups) {
            if (grp.getSkills() == null || grp.getSkills().isEmpty()) continue;
            boolean isOr = "OR".equalsIgnoreCase(grp.getOperator());
            if (isOr) {
                boolean anyMatch = grp.getSkills().stream().anyMatch(sk -> candidateHasSkill(sk, candSkillsNorm, lowerCorpus));
                if (!anyMatch) return false;
            } else {
                boolean allMatch = grp.getSkills().stream().allMatch(sk -> candidateHasSkill(sk, candSkillsNorm, lowerCorpus));
                if (!allMatch) return false;
            }
        }
        return true;
    }

    private boolean candidateHasSkill(String reqSkill, Set<String> candSkillsNorm, String lowerCorpus) {
        String canon = canonicalizeSkillAlias(reqSkill);
        if (candSkillsNorm.contains(canon)) {
            return true;
        }
        if (lowerCorpus.isBlank()) {
            return false;
        }
        // Kiểm tra bằng ranh giới từ (tránh nhầm Java với JavaScript)
        String regex = "(?<![\\p{L}\\p{N}+#.])" + Pattern.quote(canon) + "(?![\\p{L}\\p{N}+#]|\\.[\\p{L}\\p{N}])";
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(lowerCorpus).find();
    }

    private static String canonicalizeSkillAlias(String raw) {
        String norm = SkillDictionary.normalizeSkill(raw);
        if ("express.js".equals(norm) || "expressjs".equals(norm)) return "express";
        if ("postgre".equals(norm) || "postgres".equals(norm)) return "postgresql";
        return norm;
    }

    private String computeCacheKey(SearchFilters filters, int page, int size) {
        String raw = String.format("%s|%s|%s|%s|%s|%s|%d|%d",
                filters.getIndustry(),
                filters.getTitles(),
                filters.getSkills(),
                filters.getMinYears(),
                filters.getEducationLevel(),
                filters.getLocation(),
                page,
                size);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            return raw;
        }
    }

    private Long toLong(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Number n) return n.longValue();
        try { return Long.parseLong(obj.toString()); } catch (Exception e) { return null; }
    }

    private String toStr(Object obj) {
        return obj != null ? obj.toString() : null;
    }

    private BigDecimal toBigDecimal(Object obj) {
        if (obj == null) return null;
        if (obj instanceof BigDecimal bd) return bd;
        if (obj instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try { return new BigDecimal(obj.toString()); } catch (Exception e) { return null; }
    }
}
