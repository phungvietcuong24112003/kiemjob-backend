package com.kiemjob.backend.dto.auth;

public record GoogleLoginRequest(
        String code,
        String idToken,
        String accessToken,
        String redirectUri,
        String role
) {
}
