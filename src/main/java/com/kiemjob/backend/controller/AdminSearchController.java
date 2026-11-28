package com.kiemjob.backend.controller;

import com.kiemjob.backend.service.search.JobSearchIndexService;
import com.kiemjob.backend.service.search.SearchTaxonomyService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/search")
@RequiredArgsConstructor
public class AdminSearchController {

    private final JobSearchIndexService jobSearchIndexService;
    private final SearchTaxonomyService searchTaxonomyService;

    @PostMapping("/reindex-all")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> reindexAll() {
        int count = jobSearchIndexService.reindexAllInBatches(200);
        searchTaxonomyService.evictCache();
        return ResponseEntity.ok(Map.of(
                "message", "Đã đồng bộ lại chỉ mục tìm kiếm thành công",
                "indexedJobs", count
        ));
    }

    @PostMapping("/evict-taxonomy-cache")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> evictTaxonomyCache() {
        searchTaxonomyService.evictCache();
        return ResponseEntity.ok(Map.of("message", "Đã làm mới cache từ điển tìm kiếm"));
    }
}
