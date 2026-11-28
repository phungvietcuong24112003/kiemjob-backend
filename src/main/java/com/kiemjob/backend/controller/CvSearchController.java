package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.cvsearch.CvSearchRequest;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse;
import com.kiemjob.backend.security.AiRateLimiter;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.CvSearchService;
import com.kiemjob.backend.service.cvparser.SkillDictionary;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/recruiter")
public class CvSearchController {

    private final CvSearchService cvSearchService;
    private final AiRateLimiter aiRateLimiter;
    private final CurrentUserService currentUserService;

    /**
     * Tìm kiếm CV ứng viên cho nhà tuyển dụng (kết hợp câu hỏi tự nhiên và bộ lọc có cấu trúc).
     * Chỉ dành cho nhà tuyển dụng (RECRUITER) và quản trị viên (ADMIN).
     */
    @PostMapping("/cv-search")
    @PreAuthorize("hasAnyRole('RECRUITER', 'ADMIN')")
    public ResponseEntity<CvSearchResponse> searchCvs(
            @Valid @RequestBody CvSearchRequest request
    ) {
        String userIdentifier = currentUserService.currentAccount()
                .map(acc -> acc.getEmail() != null ? acc.getEmail() : String.valueOf(acc.getId()))
                .orElse("anonymous");
        aiRateLimiter.checkRateLimit(userIdentifier);

        log.info("CV Search request: query='{}', skills={}, minYears={}, size={}",
                request.getQuery(), request.getSkills(), request.getMinYears(), request.getSize());

        CvSearchResponse response = cvSearchService.search(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Gợi ý kỹ năng tự động (autocomplete) phục vụ bộ lọc tìm kiếm CV của Nhà tuyển dụng.
     */
    @GetMapping("/cv-search/skills-suggest")
    @PreAuthorize("hasAnyRole('RECRUITER', 'ADMIN')")
    public ResponseEntity<List<String>> getSkillSuggestions(
            @RequestParam(name = "q", defaultValue = "") String q,
            @RequestParam(name = "limit", defaultValue = "10") int limit
    ) {
        return ResponseEntity.ok(SkillDictionary.searchSkills(q, limit));
    }
}
