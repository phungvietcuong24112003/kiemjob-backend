package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.savedjob.SavedJobRequest;
import com.kiemjob.backend.dto.savedjob.SavedJobResponse;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.SavedJobService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/saved-jobs")
@PreAuthorize("hasRole('CANDIDATE')")
public class SavedJobController {

    private final SavedJobService savedJobService;
    private final CurrentUserService currentUserService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SavedJobResponse saveJob(
            Authentication authentication,
            @Valid @RequestBody SavedJobRequest request) {

        Long accountId = currentUserService.requireAccount().getId();
        return savedJobService.saveJob(accountId, request);
    }

    @GetMapping
    public List<SavedJobResponse> getSavedJobs(
            Authentication authentication) {

        Long accountId = currentUserService.requireAccount().getId();
        return savedJobService.getSavedJobs(accountId);
    }

    @GetMapping("/check/{jobId}")
    public boolean isSaved(
            Authentication authentication,
            @PathVariable Long jobId) {

        Long accountId = currentUserService.requireAccount().getId();
        return savedJobService.isSaved(accountId, jobId);
    }

    @DeleteMapping("/{jobId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeSavedJob(
            Authentication authentication,
            @PathVariable Long jobId) {

        Long accountId = currentUserService.requireAccount().getId();
        savedJobService.removeSavedJob(accountId, jobId);
    }
}
