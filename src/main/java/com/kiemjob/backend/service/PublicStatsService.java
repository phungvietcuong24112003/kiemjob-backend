package com.kiemjob.backend.service;

import com.kiemjob.backend.config.DateTimeConfig;
import com.kiemjob.backend.dto.publicstats.*;
import com.kiemjob.backend.repository.PublicStatsRepository;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicStatsService {

    private static final int MAX_RANGE_DAYS = 366;
    private static final int MAX_LIMIT = 20;
    private static final int MIN_SALARY_SAMPLES = 10;

    private static final Map<String, String> SKILL_CANONICAL_MAP = Map.ofEntries(
            Map.entry("react", "React"),
            Map.entry("reactjs", "React"),
            Map.entry("react.js", "React"),
            Map.entry("node", "Node.js"),
            Map.entry("nodejs", "Node.js"),
            Map.entry("node.js", "Node.js"),
            Map.entry("vue", "Vue.js"),
            Map.entry("vuejs", "Vue.js"),
            Map.entry("vue.js", "Vue.js"),
            Map.entry("next", "Next.js"),
            Map.entry("nextjs", "Next.js"),
            Map.entry("next.js", "Next.js"),
            Map.entry("postgres", "PostgreSQL"),
            Map.entry("postgresql", "PostgreSQL"),
            Map.entry("js", "JavaScript"),
            Map.entry("javascript", "JavaScript"),
            Map.entry("ts", "TypeScript"),
            Map.entry("typescript", "TypeScript"),
            Map.entry("k8s", "Kubernetes"),
            Map.entry("kubernetes", "Kubernetes"),
            Map.entry("springboot", "Spring Boot"),
            Map.entry("spring boot", "Spring Boot"),
            Map.entry("dotnet", ".NET"),
            Map.entry(".net", ".NET")
    );

    private final PublicStatsRepository publicStatsRepository;
    private final Clock clock;

    public record DateWindow(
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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian thống kê công khai tối đa là 366 ngày.");
        }

        LocalDateTime fromDt = start.atStartOfDay();
        LocalDateTime toExclusiveDt = end.plusDays(1).atStartOfDay();

        LocalDate prevEnd = start.minusDays(1);
        LocalDate prevStart = prevEnd.minusDays(spanDays - 1);
        LocalDateTime prevFromDt = prevStart.atStartOfDay();
        LocalDateTime prevToExclusiveDt = prevEnd.plusDays(1).atStartOfDay();

        String granularity = ("month".equalsIgnoreCase(requestedGranularity) || spanDays > 60) ? "month" : "day";
        return new DateWindow(fromDt, toExclusiveDt, prevFromDt, prevToExclusiveDt, granularity);
    }

    public int sanitizeLimit(Integer limit) {
        if (limit == null) return 10;
        if (limit < 1) return 1;
        return Math.min(limit, MAX_LIMIT);
    }

    @Cacheable(value = "public_stats", key = "'overview:' + #from + ':' + #to")
    public PublicOverviewStatsResponse getOverview(LocalDate from, LocalDate to) {
        DateWindow w = resolveDateWindow(from, to, null);
        PublicStatsRepository.OverviewSnapshotAndPeriod raw = publicStatsRepository.getOverview(
                w.from(), w.toExclusive(), w.prevFrom(), w.prevToExclusive(), MIN_SALARY_SAMPLES
        );

        return new PublicOverviewStatsResponse(
                raw.openJobsNow(),
                raw.approvedCompaniesNow(),
                raw.newApprovedJobsInPeriod(),
                calcDeltaPercent(raw.newApprovedJobsInPeriod(), raw.prevApprovedJobsInPeriod()),
                raw.applicationsInPeriod(),
                calcDeltaPercent(raw.applicationsInPeriod(), raw.prevApplicationsInPeriod()),
                raw.overallMedianSalaryVnd(),
                raw.salarySampleCount()
        );
    }

    @Cacheable(value = "public_stats", key = "'trend:' + #from + ':' + #to + ':' + #granularity")
    public List<HiringTrendPointResponse> getHiringTrend(LocalDate from, LocalDate to, String granularity) {
        DateWindow w = resolveDateWindow(from, to, granularity);
        return publicStatsRepository.getHiringTrend(w.from(), w.toExclusive(), w.effectiveGranularity());
    }

    @Cacheable(value = "public_stats", key = "'cat_sd:' + #from + ':' + #to + ':' + #limit")
    public List<CategorySupplyDemandResponse> getCategorySupplyDemand(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return publicStatsRepository.getCategorySupplyDemand(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(value = "public_stats", key = "'cat_salary:' + #from + ':' + #to + ':' + #limit")
    public List<CategoryMedianSalaryResponse> getCategoryMedianSalary(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return publicStatsRepository.getCategoryMedianSalary(
                w.from(), w.toExclusive(), MIN_SALARY_SAMPLES, sanitizeLimit(limit)
        );
    }

    @Cacheable(value = "public_stats", key = "'provinces:' + #from + ':' + #to + ':' + #limit")
    public List<ProvinceJobStatResponse> getTopProvinces(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        return publicStatsRepository.getTopProvinces(w.from(), w.toExclusive(), sanitizeLimit(limit));
    }

    @Cacheable(value = "public_stats", key = "'working_modes:' + #from + ':' + #to")
    public List<WorkingModeStatResponse> getWorkingModes(LocalDate from, LocalDate to) {
        DateWindow w = resolveDateWindow(from, to, null);
        return publicStatsRepository.getWorkingModes(w.from(), w.toExclusive());
    }

    @Cacheable(value = "public_stats", key = "'skills:' + #from + ':' + #to + ':' + #limit")
    public List<SkillDemandStatResponse> getTopSkills(LocalDate from, LocalDate to, Integer limit) {
        DateWindow w = resolveDateWindow(from, to, null);
        List<SkillDemandStatResponse> raw = publicStatsRepository.getRawSkillDemand(w.from(), w.toExclusive());

        Map<String, Long> merged = new LinkedHashMap<>();
        for (SkillDemandStatResponse item : raw) {
            String canonical = normalizeSkillName(item.skillName());
            merged.merge(canonical, item.jobCount(), Long::sum);
        }

        int cap = sanitizeLimit(limit);
        return merged.entrySet().stream()
                .map(e -> new SkillDemandStatResponse(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(SkillDemandStatResponse::jobCount).reversed()
                        .thenComparing(SkillDemandStatResponse::skillName))
                .limit(cap)
                .toList();
    }

    private String normalizeSkillName(String rawName) {
        if (rawName == null) return "Khác";
        String trimmed = rawName.trim();
        String compact = trimmed.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-]+", "");
        String mapped = SKILL_CANONICAL_MAP.get(compact);
        if (mapped != null) return mapped;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return SKILL_CANONICAL_MAP.getOrDefault(lower, trimmed);
    }

    private Double calcDeltaPercent(long cur, long prev) {
        if (prev == 0) {
            return cur == 0 ? 0.0 : 100.0;
        }
        return Math.round(((double) (cur - prev) / prev) * 1000.0) / 10.0;
    }
}
