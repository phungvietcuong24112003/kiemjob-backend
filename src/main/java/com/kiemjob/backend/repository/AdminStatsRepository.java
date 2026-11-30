package com.kiemjob.backend.repository;

import com.kiemjob.backend.dto.admin.stats.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@Repository
@RequiredArgsConstructor
public class AdminStatsRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public record PeriodSummary(
            long revenue,
            long successfulTransactions,
            long newCompanies,
            long newJobPosts,
            long totalApplications,
            long interviewApplications,
            long hiredCandidates
    ) {}

    public PeriodSummary getPeriodSummary(LocalDateTime from, LocalDateTime toExclusive) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = """
                SELECT
                    (
                        SELECT COALESCE(SUM(fo.amount), 0)
                        FROM featured_orders fo
                        WHERE fo.status = 'paid'
                          AND fo.refunded_at IS NULL
                          AND fo.paid_at >= :from AND fo.paid_at < :toExclusive
                    ) + (
                        SELECT COALESCE(SUM(COALESCE(jpo.verified_amount, jpo.total_amount)), 0)
                        FROM job_posting_orders jpo
                        WHERE jpo.status = 'paid'
                          AND jpo.refund_status = 'NONE'
                          AND jpo.paid_at >= :from AND jpo.paid_at < :toExclusive
                    ) AS total_revenue,
                    (
                        SELECT COUNT(*)
                        FROM featured_orders fo
                        WHERE fo.status = 'paid'
                          AND fo.refunded_at IS NULL
                          AND fo.paid_at >= :from AND fo.paid_at < :toExclusive
                    ) + (
                        SELECT COUNT(*)
                        FROM job_posting_orders jpo
                        WHERE jpo.status = 'paid'
                          AND jpo.refund_status = 'NONE'
                          AND jpo.paid_at >= :from AND jpo.paid_at < :toExclusive
                    ) AS total_tx,
                    (
                        SELECT COUNT(*)
                        FROM companies c
                        WHERE c.status <> 'deleted'
                          AND c.created_at >= :from AND c.created_at < :toExclusive
                    ) AS new_companies,
                    (
                        SELECT COUNT(*)
                        FROM job_posts jp
                        WHERE jp.posted_at >= :from AND jp.posted_at < :toExclusive
                    ) AS new_jobs,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                    ) AS total_apps,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                          AND a.status IN ('interview', 'accepted')
                    ) AS interview_apps,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                          AND a.status = 'accepted'
                    ) AS hired_apps
                """;

        return jdbcTemplate.queryForObject(sql, params, (rs, rowNum) -> new PeriodSummary(
                rs.getLong("total_revenue"),
                rs.getLong("total_tx"),
                rs.getLong("new_companies"),
                rs.getLong("new_jobs"),
                rs.getLong("total_apps"),
                rs.getLong("interview_apps"),
                rs.getLong("hired_apps")
        ));
    }

    public List<RevenuePointResponse> getRevenueSeries(LocalDateTime from, LocalDateTime toExclusive, String granularity) {
        boolean isMonth = "month".equalsIgnoreCase(granularity);
        String truncUnit = isMonth ? "month" : "day";
        String fmt = isMonth ? "YYYY-MM" : "YYYY-MM-DD";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = String.format("""
                SELECT
                    period,
                    COALESCE(SUM(featured_rev), 0) AS featured_revenue,
                    COALESCE(SUM(new_post_rev), 0) AS new_post_revenue,
                    COALESCE(SUM(renewal_rev), 0) AS renewal_revenue,
                    COALESCE(SUM(featured_rev + new_post_rev + renewal_rev), 0) AS total_revenue,
                    COUNT(*) AS tx_count
                FROM (
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', fo.paid_at), '%s') AS period,
                        fo.amount AS featured_rev,
                        0::BIGINT AS new_post_rev,
                        0::BIGINT AS renewal_rev
                    FROM featured_orders fo
                    WHERE fo.status = 'paid'
                      AND fo.refunded_at IS NULL
                      AND fo.paid_at >= :from AND fo.paid_at < :toExclusive
                    UNION ALL
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', jpo.paid_at), '%s') AS period,
                        0::BIGINT AS featured_rev,
                        CASE WHEN jpo.order_type = 'NEW_POST' THEN COALESCE(jpo.verified_amount, jpo.total_amount) ELSE 0 END AS new_post_rev,
                        CASE WHEN jpo.order_type = 'RENEWAL' THEN COALESCE(jpo.verified_amount, jpo.total_amount) ELSE 0 END AS renewal_rev
                    FROM job_posting_orders jpo
                    WHERE jpo.status = 'paid'
                      AND jpo.refund_status = 'NONE'
                      AND jpo.paid_at >= :from AND jpo.paid_at < :toExclusive
                ) combined
                GROUP BY period
                ORDER BY period ASC
                """, truncUnit, fmt, truncUnit, fmt);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new RevenuePointResponse(
                rs.getString("period"),
                rs.getLong("featured_revenue"),
                rs.getLong("new_post_revenue"),
                rs.getLong("renewal_revenue"),
                rs.getLong("total_revenue"),
                rs.getLong("tx_count")
        ));
    }

    public List<TopCompanyStatResponse> getTopCompanies(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = """
                WITH job_stats AS (
                    SELECT jp.company_id, COUNT(*) AS job_count
                    FROM job_posts jp
                    WHERE jp.posted_at >= :from AND jp.posted_at < :toExclusive
                    GROUP BY jp.company_id
                ),
                app_stats AS (
                    SELECT
                        jp.company_id,
                        COUNT(a.id) AS app_count,
                        COUNT(a.id) FILTER (WHERE a.status = 'accepted') AS hired_count
                    FROM applications a
                    JOIN job_posts jp ON jp.id = a.jobpost_id
                    WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                    GROUP BY jp.company_id
                )
                SELECT
                    c.id AS company_id,
                    c.name AS company_name,
                    c.logo_url AS logo_url,
                    COALESCE(ap.hired_count, 0) AS hired_count,
                    COALESCE(js.job_count, 0) AS job_count,
                    COALESCE(ap.app_count, 0) AS application_count
                FROM companies c
                LEFT JOIN job_stats js ON js.company_id = c.id
                LEFT JOIN app_stats ap ON ap.company_id = c.id
                WHERE c.status <> 'deleted'
                  AND (COALESCE(js.job_count, 0) > 0 OR COALESCE(ap.app_count, 0) > 0)
                ORDER BY hired_count DESC, application_count DESC, job_count DESC
                LIMIT :limit
                """;

        AtomicInteger rankCounter = new AtomicInteger(1);
        return jdbcTemplate.query(sql, params, (rs, rowNum) -> {
            long hired = rs.getLong("hired_count");
            long apps = rs.getLong("application_count");
            double hireRate = apps > 0 ? Math.round(((double) hired / apps) * 1000.0) / 10.0 : 0.0;
            return new TopCompanyStatResponse(
                    rankCounter.getAndIncrement(),
                    rs.getLong("company_id"),
                    rs.getString("company_name"),
                    rs.getString("logo_url"),
                    hired,
                    rs.getLong("job_count"),
                    apps,
                    hireRate
            );
        });
    }

    public List<TopPostStatResponse> getTopPosts(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = """
                WITH app_stats AS (
                    SELECT
                        a.jobpost_id,
                        COUNT(a.id) AS app_count,
                        COUNT(a.id) FILTER (WHERE a.status = 'accepted') AS hired_count
                    FROM applications a
                    WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                    GROUP BY a.jobpost_id
                )
                SELECT
                    jp.id AS job_id,
                    jp.title AS title,
                    c.id AS company_id,
                    c.name AS company_name,
                    COALESCE(jc.name, 'Chưa phân loại') AS category_name,
                    ap.app_count AS application_count,
                    ap.hired_count AS hired_count,
                    jp.posted_at AS posted_at,
                    jp.status AS status
                FROM app_stats ap
                JOIN job_posts jp ON jp.id = ap.jobpost_id
                JOIN companies c ON c.id = jp.company_id
                LEFT JOIN jobs_categories jc ON jc.id = jp.category_id
                ORDER BY ap.app_count DESC, ap.hired_count DESC, jp.posted_at DESC
                LIMIT :limit
                """;

        AtomicInteger rankCounter = new AtomicInteger(1);
        return jdbcTemplate.query(sql, params, (rs, rowNum) -> {
            Timestamp postedTs = rs.getTimestamp("posted_at");
            return new TopPostStatResponse(
                    rankCounter.getAndIncrement(),
                    rs.getLong("job_id"),
                    rs.getString("title"),
                    rs.getLong("company_id"),
                    rs.getString("company_name"),
                    rs.getString("category_name"),
                    rs.getLong("application_count"),
                    rs.getLong("hired_count"),
                    postedTs != null ? postedTs.toLocalDateTime() : null,
                    rs.getString("status")
            );
        });
    }

    public List<CategoryStatResponse> getTopCategories(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = """
                WITH job_stats AS (
                    SELECT jp.category_id, COUNT(*) AS job_count
                    FROM job_posts jp
                    WHERE jp.posted_at >= :from AND jp.posted_at < :toExclusive
                      AND jp.category_id IS NOT NULL
                    GROUP BY jp.category_id
                ),
                app_stats AS (
                    SELECT jp.category_id, COUNT(a.id) AS app_count
                    FROM applications a
                    JOIN job_posts jp ON jp.id = a.jobpost_id
                    WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                      AND jp.category_id IS NOT NULL
                    GROUP BY jp.category_id
                )
                SELECT
                    jc.id AS category_id,
                    jc.name AS category_name,
                    COALESCE(js.job_count, 0) AS job_count,
                    COALESCE(ap.app_count, 0) AS application_count
                FROM jobs_categories jc
                LEFT JOIN job_stats js ON js.category_id = jc.id
                LEFT JOIN app_stats ap ON ap.category_id = jc.id
                WHERE COALESCE(js.job_count, 0) > 0 OR COALESCE(ap.app_count, 0) > 0
                ORDER BY (COALESCE(js.job_count, 0) + COALESCE(ap.app_count, 0)) DESC, application_count DESC
                LIMIT :limit
                """;

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new CategoryStatResponse(
                rs.getLong("category_id"),
                rs.getString("category_name"),
                rs.getLong("job_count"),
                rs.getLong("application_count")
        ));
    }

    public List<ProvinceStatResponse> getTopProvinces(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = """
                SELECT
                    p.id AS province_id,
                    p.name AS province_name,
                    COUNT(DISTINCT ja.job_post_id) AS job_count
                FROM provinces p
                JOIN job_address ja ON ja.province_id = p.id
                JOIN job_posts jp ON jp.id = ja.job_post_id
                WHERE jp.posted_at >= :from AND jp.posted_at < :toExclusive
                GROUP BY p.id, p.name
                ORDER BY job_count DESC, p.name ASC
                LIMIT :limit
                """;

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new ProvinceStatResponse(
                rs.getLong("province_id"),
                rs.getString("province_name"),
                rs.getLong("job_count")
        ));
    }

    public FunnelStatResponse getFunnel(LocalDateTime from, LocalDateTime toExclusive) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = """
                SELECT
                    (
                        SELECT COUNT(*)
                        FROM candidate_job_interactions cji
                        WHERE cji.action_type = 'VIEW'
                          AND cji.created_at >= :from AND cji.created_at < :toExclusive
                    ) AS view_count,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                    ) AS app_count,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                          AND a.status IN ('interview', 'accepted')
                    ) AS interview_count,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        WHERE a.applied_at >= :from AND a.applied_at < :toExclusive
                          AND a.status = 'accepted'
                    ) AS hired_count
                """;

        return jdbcTemplate.queryForObject(sql, params, (rs, rowNum) -> {
            long views = rs.getLong("view_count");
            long apps = rs.getLong("app_count");
            long interviews = rs.getLong("interview_count");
            long hired = rs.getLong("hired_count");

            double viewToApply = views > 0 ? Math.round(((double) apps / views) * 1000.0) / 10.0 : 0.0;
            double applyToInterview = apps > 0 ? Math.round(((double) interviews / apps) * 1000.0) / 10.0 : 0.0;
            double interviewToHired = interviews > 0 ? Math.round(((double) hired / interviews) * 1000.0) / 10.0 : 0.0;
            double overall = views > 0 ? Math.round(((double) hired / views) * 1000.0) / 10.0 : 0.0;

            return new FunnelStatResponse(
                    views, apps, interviews, hired,
                    viewToApply, applyToInterview, interviewToHired, overall
            );
        });
    }

    public List<UserGrowthPointResponse> getUserGrowthSeries(LocalDateTime from, LocalDateTime toExclusive, String granularity) {
        boolean isMonth = "month".equalsIgnoreCase(granularity);
        String truncUnit = isMonth ? "month" : "day";
        String fmt = isMonth ? "YYYY-MM" : "YYYY-MM-DD";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = String.format("""
                SELECT
                    period,
                    COALESCE(SUM(cand_cnt), 0) AS new_candidates,
                    COALESCE(SUM(comp_cnt), 0) AS new_companies
                FROM (
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', a.created_at), '%s') AS period,
                        1::BIGINT AS cand_cnt,
                        0::BIGINT AS comp_cnt
                    FROM account a
                    WHERE LOWER(a.role) = 'candidate'
                      AND a.created_at >= :from AND a.created_at < :toExclusive
                    UNION ALL
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', c.created_at), '%s') AS period,
                        0::BIGINT AS cand_cnt,
                        1::BIGINT AS comp_cnt
                    FROM companies c
                    WHERE c.status <> 'deleted'
                      AND c.created_at >= :from AND c.created_at < :toExclusive
                ) combined
                GROUP BY period
                ORDER BY period ASC
                """, truncUnit, fmt, truncUnit, fmt);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new UserGrowthPointResponse(
                rs.getString("period"),
                rs.getLong("new_candidates"),
                rs.getLong("new_companies")
        ));
    }
}
