package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.auth.GoogleLoginRequest;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.AccountIdentity;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.repository.AccountIdentityRepository;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoogleAuthServiceTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private AccountIdentityRepository accountIdentityRepository;
    @Mock
    private CandidateRepository candidateRepository;
    @Mock
    private AuthService authService;
    @Mock
    private JwtService jwtService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private GoogleAuthService googleAuthService;

    private static final String CLIENT_ID = "577538603657-nh9gmr1jb6cnlmjtdscje6bpdf01esbr.apps.googleusercontent.com";
    private static final String CLIENT_SECRET = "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";

    @BeforeEach
    void setUp() {
        googleAuthService = new GoogleAuthService(
                accountRepository,
                accountIdentityRepository,
                candidateRepository,
                authService,
                jwtService,
                objectMapper,
                CLIENT_ID,
                CLIENT_SECRET
        );
    }

    @Test
    void loginWithGoogle_throwsWhenPayloadIsEmpty() {
        GoogleLoginRequest emptyRequest = new GoogleLoginRequest(null, null, null, null, null);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> googleAuthService.loginWithGoogle(emptyRequest)
        );

        assertTrue(ex.getMessage().contains("Thiếu thông tin xác thực Google"));
    }

    @Test
    void loginWithGoogle_throwsWhenNullRequest() {
        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> googleAuthService.loginWithGoogle(null)
        );

        assertTrue(ex.getMessage().contains("Thiếu thông tin xác thực Google"));
    }
}
