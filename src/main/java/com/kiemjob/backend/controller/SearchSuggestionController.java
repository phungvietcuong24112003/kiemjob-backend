package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.recommendation.SaveSearchHistoryRequest;
import com.kiemjob.backend.dto.recommendation.SearchSuggestionResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.SearchSuggestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/search-suggestions")
public class SearchSuggestionController {

    private final SearchSuggestionService searchSuggestionService;
    private final CurrentUserService currentUserService;

    @GetMapping
    public SearchSuggestionResponse getSuggestions() {
        Long candidateId = currentUserService.currentCandidate()
                .map(Candidate::getId)
                .orElse(null);
        return searchSuggestionService.getSuggestions(candidateId);
    }

    @PostMapping("/history")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CANDIDATE')")
    public void saveSearchKeyword(@Valid @RequestBody SaveSearchHistoryRequest request) {
        Account account = currentUserService.requireAccount();
        searchSuggestionService.saveSearchKeyword(account.getId(), request.getKeyword());
    }

    @DeleteMapping("/history/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('CANDIDATE')")
    public void deleteSearchHistoryItem(@PathVariable Long id) {
        Account account = currentUserService.requireAccount();
        searchSuggestionService.deleteSearchHistoryItem(account.getId(), id);
    }

    @DeleteMapping("/history")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('CANDIDATE')")
    public void clearSearchHistory() {
        Account account = currentUserService.requireAccount();
        searchSuggestionService.clearSearchHistory(account.getId());
    }

    @GetMapping("/autocomplete")
    public List<String> getAutocomplete(@RequestParam(defaultValue = "") String q) {
        return searchSuggestionService.getAutocompleteSuggestions(q);
    }
}
