package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.publicstats.*;
import com.kiemjob.backend.service.PublicStatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/public/stats")
@RequiredArgsConstructor
public class PublicStatsController {

    private final PublicStatsService publicStatsService;

    @GetMapping("/overview")
    public PublicOverviewStatsResponse getOverview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return publicStatsService.getOverview(from, to);
    }

    @GetMapping("/hiring-trend")
    public List<HiringTrendPointResponse> getHiringTrend(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String granularity
    ) {
        return publicStatsService.getHiringTrend(from, to, granularity);
    }

    @GetMapping("/categories/supply-demand")
    public List<CategorySupplyDemandResponse> getCategorySupplyDemand(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "10") Integer limit
    ) {
        return publicStatsService.getCategorySupplyDemand(from, to, limit);
    }

    @GetMapping("/categories/median-salary")
    public List<CategoryMedianSalaryResponse> getCategoryMedianSalary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "10") Integer limit
    ) {
        return publicStatsService.getCategoryMedianSalary(from, to, limit);
    }

    @GetMapping("/provinces")
    public List<ProvinceJobStatResponse> getTopProvinces(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "10") Integer limit
    ) {
        return publicStatsService.getTopProvinces(from, to, limit);
    }

    @GetMapping("/working-modes")
    public List<WorkingModeStatResponse> getWorkingModes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return publicStatsService.getWorkingModes(from, to);
    }

    @GetMapping("/skills")
    public List<SkillDemandStatResponse> getTopSkills(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "10") Integer limit
    ) {
        return publicStatsService.getTopSkills(from, to, limit);
    }
}
