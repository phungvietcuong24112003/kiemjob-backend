package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.recommendation.RecommendedJobResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.JobRecommendationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/recommendations")
public class RecommendationController {

    private final JobRecommendationService recommendationService;
    private final CurrentUserService currentUserService;

    @GetMapping("/jobs")
    public Page<RecommendedJobResponse> getRecommendedJobs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        Long accountId = currentUserService.currentAccount().map(Account::getId).orElse(null);
        int validPage = Math.max(0, page);
        int validSize = Math.min(50, Math.max(1, size));
        Pageable pageable = PageRequest.of(validPage, validSize);
        return recommendationService.getRecommendedJobs(accountId, pageable);
    }
}
