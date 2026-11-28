package com.kiemjob.backend.dto.admin;

import java.time.LocalDateTime;

public record AdminAccountResponse(
        Long id,
        String email,
        String name,
        String role,
        boolean emailVerified,
        String status,
        LocalDateTime createdAt
) {}
