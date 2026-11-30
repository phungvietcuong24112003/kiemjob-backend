package com.kiemjob.backend.dto.admin.stats;

import java.io.Serializable;

public record KpiMetric(
        long value,
        long previousValue,
        Double changePercent
) implements Serializable {
    public static KpiMetric of(long value, long previousValue) {
        Double pct;
        if (previousValue == 0) {
            pct = value == 0 ? 0.0 : 100.0;
        } else {
            pct = Math.round(((double) (value - previousValue) / previousValue) * 1000.0) / 10.0;
        }
        return new KpiMetric(value, previousValue, pct);
    }
}
