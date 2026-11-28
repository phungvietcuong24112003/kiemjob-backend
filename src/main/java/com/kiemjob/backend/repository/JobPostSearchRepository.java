package com.kiemjob.backend.repository;

import com.kiemjob.backend.service.search.SearchTaxonomyService.QueryExpansion;
import com.kiemjob.backend.service.search.VietnameseTextNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Repository truy vấn Hybrid Search thuần PostgreSQL:
 * Kết hợp Full-Text Search (tsvector + GIN), Compact Matching, pg_trgm,
 * mở rộng từ điển có kiểm soát và tính điểm xếp hạng theo độ liên quan.
 */
@Repository
@RequiredArgsConstructor
public class JobPostSearchRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public Page<Long> searchJobIds(
            QueryExpansion expansion,
            String status,
            Long companyId,
            Long categoryId,
            Long provinceId,
            BigDecimal salaryMin,
            BigDecimal salaryMax,
            String workingMode,
            List<Long> skillIds,
            Long specializationId,
            boolean isAdmin,
            boolean isOwnerRecruiter,
            String sort,
            Pageable pageable
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        List<String> whereClauses = new ArrayList<>();

        // 1. Điều kiện phân quyền & trạng thái tin (giữ nguyên logic JobPostSpecification)
        if (!isAdmin && !isOwnerRecruiter) {
            whereClauses.add("jp.status = 'open'");
            whereClauses.add("jp.moderation_status = 'APPROVED'");
            whereClauses.add("EXISTS (SELECT 1 FROM companies c WHERE c.id = jp.company_id AND c.status = 'approved')");
            whereClauses.add("(jp.application_deadline IS NULL OR jp.application_deadline >= CURRENT_DATE)");
            whereClauses.add("(jp.posting_type = 'FREE' OR (jp.posting_type = 'PAID' AND jp.paid_until IS NOT NULL AND jp.paid_until >= CURRENT_TIMESTAMP))");
        } else if (status != null && !status.isBlank()) {
            whereClauses.add("LOWER(jp.status) = :status");
            params.addValue("status", status.trim().toLowerCase());
        }

        // 2. Các bộ lọc hiện có
        if (companyId != null) {
            whereClauses.add("jp.company_id = :companyId");
            params.addValue("companyId", companyId);
        }
        if (categoryId != null) {
            whereClauses.add("jp.category_id = :categoryId");
            params.addValue("categoryId", categoryId);
        }
        if (provinceId != null) {
            whereClauses.add("EXISTS (SELECT 1 FROM job_address ja WHERE ja.job_post_id = jp.id AND ja.province_id = :provinceId)");
            params.addValue("provinceId", provinceId);
        }
        if (workingMode != null && !workingMode.isBlank()) {
            List<String> modes = Arrays.stream(workingMode.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(String::toLowerCase)
                    .toList();
            if (!modes.isEmpty()) {
                whereClauses.add("LOWER(jp.workingmode) IN (:workingModes)");
                params.addValue("workingModes", modes);
            }
        }
        if (salaryMin != null) {
            whereClauses.add("COALESCE(jp.salary_max, jp.salary_min) >= :salaryMin");
            params.addValue("salaryMin", salaryMin);
        }
        if (salaryMax != null) {
            whereClauses.add("COALESCE(jp.salary_min, jp.salary_max) <= :salaryMax");
            params.addValue("salaryMax", salaryMax);
        }
        if (skillIds != null && !skillIds.isEmpty()) {
            whereClauses.add("EXISTS (SELECT 1 FROM job_skills js WHERE js.jobid = jp.id AND js.skill_id IN (:skillIds))");
            params.addValue("skillIds", skillIds);
        }
        if (specializationId != null) {
            whereClauses.add("EXISTS (SELECT 1 FROM job_post_specializations jps WHERE jps.job_post_id = jp.id AND jps.specialization_id = :specializationId)");
            params.addValue("specializationId", specializationId);
        }

        // 3. Xây dựng biểu thức Hybrid Search & Scoring
        String folded = expansion.foldedKeyword();
        String compact = expansion.compactKeyword();

        List<String> basePhrases = new ArrayList<>();
        basePhrases.add(folded);
        basePhrases.addAll(expansion.exactAliases());
        String baseTsQuery = VietnameseTextNormalizer.toOrTsQuery(basePhrases);
        String phraseTsQuery = VietnameseTextNormalizer.toPhraseTsQuery(folded);

        List<String> rolePhrases = new ArrayList<>(expansion.roleTerms());
        String roleTsQuery = VietnameseTextNormalizer.toOrTsQuery(rolePhrases);

        List<String> skillPhrases = new ArrayList<>();
        skillPhrases.add(folded);
        skillPhrases.addAll(expansion.exactAliases());
        skillPhrases.addAll(expansion.skillTerms());
        String baseOrSkillTsQuery = VietnameseTextNormalizer.toOrTsQuery(skillPhrases);

        List<String> specPhrases = new ArrayList<>();
        specPhrases.add(folded);
        specPhrases.addAll(expansion.exactAliases());
        specPhrases.addAll(expansion.roleTerms());
        String baseOrRoleTsQuery = VietnameseTextNormalizer.toOrTsQuery(specPhrases);

        params.addValue("folded", folded);
        params.addValue("foldedPrefix", folded + "%");
        params.addValue("compactPattern", "%" + compact + "%");
        params.addValue("baseTsQuery", baseTsQuery);
        params.addValue("phraseTsQuery", phraseTsQuery);
        params.addValue("roleTsQuery", roleTsQuery);
        params.addValue("baseOrSkillTsQuery", baseOrSkillTsQuery);
        params.addValue("baseOrRoleTsQuery", baseOrRoleTsQuery);

        List<String> matchConditions = new ArrayList<>();
        List<String> scoreTerms = new ArrayList<>();

        // Tầng 1: Khớp chính xác tiêu đề (+100)
        scoreTerms.add("(CASE WHEN sd.title_folded = :folded OR sd.title_folded LIKE :foldedPrefix THEN 100 ELSE 0 END)");
        matchConditions.add("sd.title_folded = :folded OR sd.title_folded LIKE :foldedPrefix");

        // Tầng 2: Khớp cụm từ nguyên vẹn hoặc viết liền trong tiêu đề (+85)
        if (!phraseTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.title_folded) @@ to_tsquery('simple', :phraseTsQuery) THEN 85 ELSE 0 END)");
            matchConditions.add("to_tsvector('simple', sd.title_folded) @@ to_tsquery('simple', :phraseTsQuery)");
        }
        if (compact.length() >= 3) {
            scoreTerms.add("(CASE WHEN sd.title_compact LIKE :compactPattern THEN 85 ELSE 0 END)");
            matchConditions.add("sd.title_compact LIKE :compactPattern");
        }

        // Tầng 3: Tiêu đề khớp từ khóa gốc/đồng nghĩa hoặc chức danh tương đương (+70)
        if (!baseTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.title_folded) @@ to_tsquery('simple', :baseTsQuery) THEN 70 ELSE 0 END)");
            matchConditions.add("sd.search_vector @@ to_tsquery('simple', :baseTsQuery)");
        }
        if (!roleTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.title_folded) @@ to_tsquery('simple', :roleTsQuery) THEN 70 ELSE 0 END)");
            matchConditions.add("sd.search_vector @@ to_tsquery('simple', :roleTsQuery)");
        }

        // Tầng 4: Khớp kỹ năng chính (+55)
        if (!baseOrSkillTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.skills_folded) @@ to_tsquery('simple', :baseOrSkillTsQuery) THEN 55 ELSE 0 END)");
            matchConditions.add("sd.search_vector @@ to_tsquery('simple', :baseOrSkillTsQuery)");
        }
        if (compact.length() >= 3) {
            scoreTerms.add("(CASE WHEN sd.skills_compact LIKE :compactPattern THEN 55 ELSE 0 END)");
            matchConditions.add("sd.skills_compact LIKE :compactPattern");
        }

        // Tầng 5: Khớp chuyên môn con (+45)
        if (!baseOrRoleTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.specializations_folded) @@ to_tsquery('simple', :baseOrRoleTsQuery) THEN 45 ELSE 0 END)");
        }

        // Tầng 6: Khớp danh mục ngành nghề (+35)
        if (!baseTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.category_folded) @@ to_tsquery('simple', :baseTsQuery) THEN 35 ELSE 0 END)");
        }
        if (compact.length() >= 3) {
            scoreTerms.add("(CASE WHEN sd.category_compact LIKE :compactPattern THEN 35 ELSE 0 END)");
            matchConditions.add("sd.category_compact LIKE :compactPattern");
        }
        if (!expansion.categoryIds().isEmpty()) {
            params.addValue("expandedCategoryIds", expansion.categoryIds());
            scoreTerms.add("(CASE WHEN jp.category_id IN (:expandedCategoryIds) THEN 35 ELSE 0 END)");
            matchConditions.add("jp.category_id IN (:expandedCategoryIds)");
        }

        // Tầng 7: Khớp mô tả & yêu cầu chi tiết (+20)
        if (!baseOrSkillTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.details_folded) @@ to_tsquery('simple', :baseOrSkillTsQuery) THEN 20 ELSE 0 END)");
        }

        // Tầng 8: Khớp tên công ty hoặc fuzzy pg_trgm (+15)
        if (!baseTsQuery.isEmpty()) {
            scoreTerms.add("(CASE WHEN to_tsvector('simple', sd.company_folded) @@ to_tsquery('simple', :baseTsQuery) THEN 15 ELSE 0 END)");
        }
        if (folded.length() >= 4) {
            scoreTerms.add("(CASE WHEN similarity(sd.title_folded, :folded) > 0.35 THEN 15 ELSE 0 END)");
            matchConditions.add("similarity(sd.title_folded, :folded) > 0.35");
        }

        whereClauses.add("(" + String.join(" OR ", matchConditions) + ")");

        String whereSql = String.join(" AND ", whereClauses);
        String scoreSql = String.join(" + ", scoreTerms);

        String countSql = """
                SELECT COUNT(*)
                FROM job_posts jp
                JOIN job_post_search_docs sd ON sd.job_post_id = jp.id
                WHERE """ + " " + whereSql;

        Long total = jdbcTemplate.queryForObject(countSql, params, Long.class);
        long totalElements = total != null ? total : 0L;
        if (totalElements == 0L) {
            return new PageImpl<>(List.of(), pageable, 0L);
        }

        String featuredRankSql = "(CASE WHEN jp.is_featured = true AND (jp.featured_until IS NULL OR jp.featured_until > CURRENT_TIMESTAMP) THEN 1 ELSE 0 END)";
        String sortOption = (sort != null) ? sort.trim().toLowerCase() : "relevance";
        String orderBySql = switch (sortOption) {
            case "salary_desc" -> featuredRankSql + " DESC, COALESCE(jp.salary_max, jp.salary_min) DESC NULLS LAST, relevance_score DESC, jp.id DESC";
            case "featured" -> featuredRankSql + " DESC, jp.featured_until DESC NULLS LAST, relevance_score DESC, jp.id DESC";
            case "newest", "latest" -> featuredRankSql + " DESC, jp.posted_at DESC NULLS LAST, jp.id DESC";
            default -> "relevance_score DESC, " + featuredRankSql + " DESC, jp.posted_at DESC NULLS LAST, jp.id DESC";
        };

        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());

        String dataSql = "SELECT jp.id, (" + scoreSql + ") AS relevance_score " +
                "FROM job_posts jp " +
                "JOIN job_post_search_docs sd ON sd.job_post_id = jp.id " +
                "WHERE " + whereSql + " " +
                "ORDER BY " + orderBySql + " " +
                "LIMIT :limit OFFSET :offset";

        List<Long> ids = jdbcTemplate.query(dataSql, params, (rs, rowNum) -> rs.getLong("id"));
        return new PageImpl<>(ids, pageable, totalElements);
    }
}
