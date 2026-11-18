package com.kiemjob.backend.dto.notification;

import com.kiemjob.backend.entity.NotificationType;
import java.time.LocalDateTime;

public record NotificationResponse(
    Long id,
    Long accountId,
    String title,
    String content,
    NotificationType type,
    Long refId,
    boolean isRead,
    LocalDateTime createdAt,
    LocalDateTime readAt
) {}
