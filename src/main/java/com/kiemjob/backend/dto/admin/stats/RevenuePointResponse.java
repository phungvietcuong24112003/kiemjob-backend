package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record RevenuePointResponse(
        String period,
        long featuredRevenue,
        long newPostRevenue,
        long renewalRevenue,
        long totalRevenue,
        long transactionCount
) implements Serializable {
}
