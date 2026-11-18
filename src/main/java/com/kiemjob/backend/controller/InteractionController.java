package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.recommendation.InteractionRequest;
import com.kiemjob.backend.dto.recommendation.InteractionResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.CandidateInteractionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/interactions")
public class InteractionController {

    private final CandidateInteractionService interactionService;
    private final CurrentUserService currentUserService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CANDIDATE')")
    public InteractionResponse recordInteraction(@Valid @RequestBody InteractionRequest request) {
        Account account = currentUserService.requireAccount();
        return interactionService.recordInteraction(account.getId(), request);
    }
}
