package com.kiemjob.backend.repository;

import com.kiemjob.backend.dto.publicstats.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class PublicStatsRepository {

    private static final String APPROVED_PUBLISHED_JOB_COND =
            "jp.status IN ('open', 'closed', 'expired') AND jp.moderation_status = 'APPROVED' AND c.status = 'approved'";

    private static final String SALARY_MIDPOINT_EXPR = """
            CASE
                WHEN COALESCE(jp.salary_min, 0) > 0 AND COALESCE(jp.salary_max, 0) > 0
                    THEN (jp.salary_min + jp.salary_max) / 2.0
                WHEN COALESCE(jp.salary_min, 0) > 0
                    THEN jp.salary_min
                ELSE jp.salary_max
            END
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public record OverviewSnapshotAndPeriod(
            long openJobsNow,
            long approvedCompaniesNow,
            long newApprovedJobsInPeriod,
            long prevApprovedJobsInPeriod,
            long applicationsInPeriod,
            long prevApplicationsInPeriod,
            Long overallMedianSalaryVnd,
            long salarySampleCount
    ) {}

    public OverviewSnapshotAndPeriod getOverview(
            LocalDateTime from,
            LocalDateTime toExclusive,
            LocalDateTime prevFrom,
            LocalDateTime prevToExclusive,
            int minSalarySamples
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("prevFrom", Timestamp.valueOf(prevFrom))
                .addValue("prevToExclusive", Timestamp.valueOf(prevToExclusive));

        String sql = String.format("""
                SELECT
                    (
                        SELECT COUNT(*)
                        FROM job_posts jp
                        JOIN companies c ON c.id = jp.company_id
                        WHERE jp.status = 'open'
                          AND jp.moderation_status = 'APPROVED'
                          AND c.status = 'approved'
                    ) AS open_jobs_now,
                    (
                        SELECT COUNT(*)
                        FROM companies c
                        WHERE c.status = 'approved'
                    ) AS approved_companies_now,
                    (
                        SELECT COUNT(*)
                        FROM job_posts jp
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                    ) AS new_jobs_period,
                    (
                        SELECT COUNT(*)
                        FROM job_posts jp
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND jp.posted_at >= :prevFrom AND jp.posted_at < :prevToExclusive
                    ) AS prev_jobs_period,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        JOIN job_posts jp ON jp.id = a.jobpost_id
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND a.applied_at >= :from AND a.applied_at < :toExclusive
                    ) AS apps_period,
                    (
                        SELECT COUNT(*)
                        FROM applications a
                        JOIN job_posts jp ON jp.id = a.jobpost_id
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND a.applied_at >= :prevFrom AND a.applied_at < :prevToExclusive
                    ) AS prev_apps_period,
                    (
                        SELECT COUNT(*)
                        FROM job_posts jp
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                          AND (COALESCE(jp.salary_min, 0) > 0 OR COALESCE(jp.salary_max, 0) > 0)
                    ) AS salary_samples,
                    (
                        SELECT ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY (%s)))
                        FROM job_posts jp
                        JOIN companies c ON c.id = jp.company_id
                        WHERE %s
                          AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                          AND (COALESCE(jp.salary_min, 0) > 0 OR COALESCE(jp.salary_max, 0) > 0)
                    ) AS median_salary
                """,
                APPROVED_PUBLISHED_JOB_COND,
                APPROVED_PUBLISHED_JOB_COND,
                APPROVED_PUBLISHED_JOB_COND,
                APPROVED_PUBLISHED_JOB_COND,
                APPROVED_PUBLISHED_JOB_COND,
                SALARY_MIDPOINT_EXPR,
                APPROVED_PUBLISHED_JOB_COND
        );

        return jdbcTemplate.queryForObject(sql, params, (rs, rowNum) -> {
            long samples = rs.getLong("salary_samples");
            Number medianNum = (Number) rs.getObject("median_salary");
            Long median = (samples >= minSalarySamples && medianNum != null) ? medianNum.longValue() : null;
            return new OverviewSnapshotAndPeriod(
                    rs.getLong("open_jobs_now"),
                    rs.getLong("approved_companies_now"),
                    rs.getLong("new_jobs_period"),
                    rs.getLong("prev_jobs_period"),
                    rs.getLong("apps_period"),
                    rs.getLong("prev_apps_period"),
                    median,
                    samples
            );
        });
    }

    public List<HiringTrendPointResponse> getHiringTrend(LocalDateTime from, LocalDateTime toExclusive, String granularity) {
        boolean isMonth = "month".equalsIgnoreCase(granularity);
        String truncUnit = isMonth ? "month" : "day";
        String fmt = isMonth ? "YYYY-MM" : "YYYY-MM-DD";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = String.format("""
                SELECT
                    period,
                    COALESCE(SUM(job_cnt), 0) AS new_jobs,
                    COALESCE(SUM(app_cnt), 0) AS applications
                FROM (
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', jp.posted_at), '%s') AS period,
                        1::BIGINT AS job_cnt,
                        0::BIGINT AS app_cnt
                    FROM job_posts jp
                    JOIN companies c ON c.id = jp.company_id
                    WHERE %s
                      AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                    UNION ALL
                    SELECT
                        TO_CHAR(DATE_TRUNC('%s', a.applied_at), '%s') AS period,
                        0::BIGINT AS job_cnt,
                        1::BIGINT AS app_cnt
                    FROM applications a
                    JOIN job_posts jp ON jp.id = a.jobpost_id
                    JOIN companies c ON c.id = jp.company_id
                    WHERE %s
                      AND a.applied_at >= :from AND a.applied_at < :toExclusive
                ) combined
                GROUP BY period
                ORDER BY period ASC
                """, truncUnit, fmt, APPROVED_PUBLISHED_JOB_COND, truncUnit, fmt, APPROVED_PUBLISHED_JOB_COND);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new HiringTrendPointResponse(
                rs.getString("period"),
                rs.getLong("new_jobs"),
                rs.getLong("applications")
        ));
    }

    public List<CategorySupplyDemandResponse> getCategorySupplyDemand(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = String.format("""
                WITH job_stats AS (
                    SELECT jp.category_id, COUNT(*) AS job_count
                    FROM job_posts jp
                    JOIN companies c ON c.id = jp.company_id
                    WHERE %s
                      AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                    GROUP BY jp.category_id
                ),
                app_stats AS (
                    SELECT jp.category_id, COUNT(a.id) AS app_count
                    FROM applications a
                    JOIN job_posts jp ON jp.id = a.jobpost_id
                    JOIN companies c ON c.id = jp.company_id
                    WHERE %s
                      AND a.applied_at >= :from AND a.applied_at < :toExclusive
                    GROUP BY jp.category_id
                )
                SELECT
                    jc.name AS category_name,
                    COALESCE(js.job_count, 0) AS job_count,
                    COALESCE(ap.app_count, 0) AS application_count
                FROM jobs_categories jc
                LEFT JOIN job_stats js ON js.category_id = jc.id
                LEFT JOIN app_stats ap ON ap.category_id = jc.id
                WHERE COALESCE(js.job_count, 0) > 0 OR COALESCE(ap.app_count, 0) > 0
                ORDER BY job_count DESC, application_count DESC
                LIMIT :limit
                """, APPROVED_PUBLISHED_JOB_COND, APPROVED_PUBLISHED_JOB_COND);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> {
            long jobs = rs.getLong("job_count");
            long apps = rs.getLong("application_count");
            double ratio = jobs > 0 ? Math.round(((double) apps / jobs) * 10.0) / 10.0 : 0.0;
            return new CategorySupplyDemandResponse(
                    rs.getString("category_name"),
                    jobs,
                    apps,
                    ratio
            );
        });
    }

    public List<CategoryMedianSalaryResponse> getCategoryMedianSalary(
            LocalDateTime from,
            LocalDateTime toExclusive,
            int minSamples,
            int limit
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("minSamples", minSamples)
                .addValue("limit", limit);

        String sql = String.format("""
                SELECT
                    jc.name AS category_name,
                    ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY (%s)))::BIGINT AS median_salary_vnd,
                    COUNT(*) AS sample_count
                FROM job_posts jp
                JOIN companies c ON c.id = jp.company_id
                JOIN jobs_categories jc ON jc.id = jp.category_id
                WHERE %s
                  AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                  AND (COALESCE(jp.salary_min, 0) > 0 OR COALESCE(jp.salary_max, 0) > 0)
                GROUP BY jc.id, jc.name
                HAVING COUNT(*) >= :minSamples
                ORDER BY median_salary_vnd DESC
                LIMIT :limit
                """, SALARY_MIDPOINT_EXPR, APPROVED_PUBLISHED_JOB_COND);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new CategoryMedianSalaryResponse(
                rs.getString("category_name"),
                rs.getLong("median_salary_vnd"),
                rs.getLong("sample_count")
        ));
    }

    public List<ProvinceJobStatResponse> getTopProvinces(LocalDateTime from, LocalDateTime toExclusive, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive))
                .addValue("limit", limit);

        String sql = String.format("""
                SELECT
                    p.name AS province_name,
                    COUNT(DISTINCT ja.job_post_id) AS job_count
                FROM provinces p
                JOIN job_address ja ON ja.province_id = p.id
                JOIN job_posts jp ON jp.id = ja.job_post_id
                JOIN companies c ON c.id = jp.company_id
                WHERE %s
                  AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                GROUP BY p.id, p.name
                ORDER BY job_count DESC, p.name ASC
                LIMIT :limit
                """, APPROVED_PUBLISHED_JOB_COND);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new ProvinceJobStatResponse(
                rs.getString("province_name"),
                rs.getLong("job_count")
        ));
    }

    public List<WorkingModeStatResponse> getWorkingModes(LocalDateTime from, LocalDateTime toExclusive) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = String.format("""
                SELECT
                    LOWER(TRIM(jp.workingmode)) AS working_mode,
                    COUNT(*) AS job_count
                FROM job_posts jp
                JOIN companies c ON c.id = jp.company_id
                WHERE %s
                  AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                  AND jp.workingmode IS NOT NULL
                GROUP BY LOWER(TRIM(jp.workingmode))
                ORDER BY job_count DESC
                """, APPROVED_PUBLISHED_JOB_COND);

        List<WorkingModeStatResponse> raw = jdbcTemplate.query(sql, params, (rs, rowNum) -> {
            String mode = rs.getString("working_mode");
            return new WorkingModeStatResponse(mode, mapWorkingModeLabel(mode), rs.getLong("job_count"), 0.0);
        });

        long total = raw.stream().mapToLong(WorkingModeStatResponse::jobCount).sum();
        return raw.stream()
                .map(r -> new WorkingModeStatResponse(
                        r.workingMode(),
                        r.label(),
                        r.jobCount(),
                        total > 0 ? Math.round(((double) r.jobCount() / total) * 1000.0) / 10.0 : 0.0
                ))
                .toList();
    }

    public List<SkillDemandStatResponse> getRawSkillDemand(LocalDateTime from, LocalDateTime toExclusive) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.valueOf(from))
                .addValue("toExclusive", Timestamp.valueOf(toExclusive));

        String sql = String.format("""
                SELECT
                    s.name AS skill_name,
                    COUNT(DISTINCT js.jobid) AS job_count
                FROM job_skills js
                JOIN skill s ON s.id = js.skill_id
                JOIN job_posts jp ON jp.id = js.jobid
                JOIN companies c ON c.id = jp.company_id
                WHERE %s
                  AND jp.posted_at >= :from AND jp.posted_at < :toExclusive
                GROUP BY s.id, s.name
                ORDER BY job_count DESC
                """, APPROVED_PUBLISHED_JOB_COND);

        return jdbcTemplate.query(sql, params, (rs, rowNum) -> new SkillDemandStatResponse(
                rs.getString("skill_name"),
                rs.getLong("job_count")
        ));
    }

    private String mapWorkingModeLabel(String mode) {
        if (mode == null) return "Khác";
        return switch (mode) {
            case "onsite" -> "Làm tại văn phòng (Onsite)";
            case "hybrid" -> "Kết hợp (Hybrid)";
            case "remote" -> "Từ xa (Remote)";
            case "fulltime", "full-time" -> "Toàn thời gian";
            case "parttime", "part-time" -> "Bán thời gian";
            default -> mode;
        };
    }
}
