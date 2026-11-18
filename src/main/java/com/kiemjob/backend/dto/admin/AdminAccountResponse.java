package com.kiemjob.backend.dto.admin;

public record AdminAccountResponse(
        Long id,
        String email,
        String name,
        String role,
        boolean emailVerified,
        String status
) {}
