package com.pricepilot.forecast.evaluation;

import java.time.Instant;
import java.util.List;

/**
 * Immutable result of daily UTC Zero-Order Hold resampling over ADR-17 eligible observations.
 */
public record ResampledDailySeries(
        List<DailyPricePoint> points,
        int distinctGenuineDays,
        long longestGapDays,
        boolean discontinuous,
        boolean stale,
        Instant latestObservedAt
) {
}
