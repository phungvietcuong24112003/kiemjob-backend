package com.kiemjob.backend.service;

import com.kiemjob.backend.config.DateTimeConfig;
import com.kiemjob.backend.dto.admin.stats.*;
import com.kiemjob.backend.repository.AdminStatsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminStatsService {

    private static final int MAX_RANGE_DAYS = 732;
    private static final int MAX_LIMIT = 50;

    private final AdminStatsRepository adminStatsRepository;
    private final Clock clock;

    public record DateWindow(
            LocalDate fromDate,
            LocalDate toDate,
            LocalDateTime from,
            LocalDateTime toExclusive,
            LocalDateTime prevFrom,
            LocalDateTime prevToExclusive,
            String effectiveGranularity
    ) {}

    public DateWindow resolveDateWindow(LocalDate from, LocalDate to, String requestedGranularity) {
        LocalDate today = LocalDate.now(clock.withZone(DateTimeConfig.VIETNAM_ZONE));
        LocalDate start = from != null ? from : today.withDayOfMonth(1);
        LocalDate end = to != null ? to : today;

        if (start.isAfter(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày bắt đầu (from) không được lớn hơn ngày kết thúc (to).");
        }

        long spanDays = ChronoUnit.DAYS.between(start, end) + 1;
        if (spanDays > MAX_RANGE_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian thống kê tối đa là 2 năm.");
        }

        LocalDateTime fromDt = start.atStartOfDay();
        LocalDateTime toExclusiveDt = end.plusDays(1).atStartOfDay();

        LocalDate prevEnd = start.minusDays(1);
        LocalDate prevStart = prevEnd.minusDays(spanDays - 1);
        LocalDateTime prevFromDt = prevStart.atStartOfDay();
        LocalDateTime prevToExclusiveDt = prevEnd.plusDays(1).atStartOfDay();

        String granularity;
        if ("month".equalsIgnoreCase(requestedGranularity)) {
            granularity = "month";
        } else if ("day".equalsIgnoreCase(requestedGranularity)) {
            granularity = spanDays > 90 ? "month" : "day";
        } else {
            granularity = spanDays > 60 ? "month" : "day";
        }

        return new DateWindow(start, end, fromDt, toExclusiveDt, prevFromDt, prevToExclusiveDt, granularity);
    }

    public int sanitizeLimit(Integer limit) {
        if (limit == null) return 10;
        if (limit < 1) return 1;
        return Math.min(limit, MAX_LIMIT);
    }

    @Cacheable(
            value = "admin_stats",
            key = "'overview:' + #from + ':' + #to"
    )
    public AdminOverviewStatsResponse getOverview(LocalDate from, LocalDate to) {
        DateWindow w = resolveDateWindow(from, to, null);
        AdminStatsRepository.PeriodSummary cur = adminStatsRepository.getPeriodSummary(w.from(), w.toExclusive());
        AdminStatsRepository.PeriodSummary prev = adminStatsRepository.getPeriodSummary(w.prevFrom(), w.prevToExclusive());

        double applyToInterview = cur.totalApplications() > 0
                ? round1((double) cur.interviewApplications() / cur.totalApplications() * 100.0) : 0.0;
        double interviewToHired = cur.interviewApplications() > 0
                ? round1((double) cur.hiredCandidates() / cur.interviewApplications() * 100.0) : 0.0;
        double applyToHired = cur.totalApplications() > 0
                ? round1((double) cur.hiredCandidates() / cur.totalApplications() * 100.0) : 0.0;
        double prevApplyToHired = prev.totalApplications() > 0
                ? round1((double) prev.hiredCandidates() / prev.totalApplications() * 100.0) : 0.0;

        return new AdminOverviewStatsResponse(
                KpiMetric.of(cur.revenue(), prev.revenue()),
                KpiMetric.of(cur.successfulTransactions(), prev.successfulTransactions()),
                KpiMetric.of(cur.newCompanies(), prev.newCompanies()),
                KpiMetric.of(cur.newJobPosts(), prev.newJobPosts()),
                KpiMetric.of(cur.totalApplications(), prev.totalApplications()),
                KpiMetric.of(cur.hiredCandidates(), prev.hiredCandidates()),
                applyToInterview,
                interviewToHired,
                applyToHired,
                prevApplyToHired
        );
    }

    @Cacheable(
            value = "admin_stats",
            key = "'revenue:' + #from + ':' + #to + ':' + #granularity"
    )
    public List<RevenuePointResponse> getRevenue(LocalDate from, LocalDate to, String granularity) {
        DateWindow w = resolveDateWindow(from, to, granularity);
        return adminStatsRepository.getRevenueSeries(w.from(), w.toExclusive(), w.effectiveGranularity());
    }

    @Cacheable(
            value = "admin_stats",
            key = "'top_companies:' + #from + ':' + #to + ':' + #limit"
    )
    public List<TopCompanyStatResponse> getTopCompanies(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return adminStatsRepository.getTopCompanies(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(
            value = "admin_stats",
            key = "'top_posts:' + #from + ':' + #to + ':' + #limit"
    )
    public List<TopPostStatResponse> getTopPosts(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return adminStatsRepository.getTopPosts(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(
            value = "admin_stats",
            key = "'top_categories:' + #from + ':' + #to + ':' + #limit"
    )
    public List<CategoryStatResponse> getTopCategories(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return adminStatsRepository.getTopCategories(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(
            value = "admin_stats",
            key = "'top_provinces:' + #from + ':' + #to + ':' + #limit"
    )
    public List<ProvinceStatResponse> getTopProvinces(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return adminStatsRepository.getTopProvinces(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(
            value = "admin_stats",
            key = "'funnel:' + #from + ':' + #to"
    )
    public FunnelStatResponse getFunnel(LocalDate from, LocalDate to) {
        DateWindow w = resolveDateWindow(from, to, null);
        return adminStatsRepository.getFunnel(w.from(), w.toExclusive());
    }

    @Cacheable(
            value = "admin_stats",
            key = "'user_growth:' + #from + ':' + #to + ':' + #granularity"
    )
    public List<UserGrowthPointResponse> getUserGrowth(LocalDate from, LocalDate to, String granularity) {
        DateWindow w = resolveDateWindow(from, to, granularity);
        return adminStatsRepository.getUserGrowthSeries(w.from(), w.toExclusive(), w.effectiveGranularity());
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }
}
