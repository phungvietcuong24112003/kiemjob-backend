package com.kiemjob.backend.dto.moderation;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Trạng thái tiến trình chấm điểm AI hàng loạt (lưu trong bộ nhớ ứng dụng).
 */
public record BatchModerationStatusResponse(
        String status,
        int total,
        int processed,
        int succeeded,
        int failed,
        int skipped,
        int remaining,
        Long currentJobId,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        String startedByEmail,
        String stopReason,
        List<BatchErrorItem> recentErrors
) {
    public record BatchErrorItem(
            Long jobId,
            String message,
            LocalDateTime occurredAt
    ) {}
}
