package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Single daily UTC price slot produced by Zero-Order Hold resampling.
 * Convention: Each {@code utcDate} represents the end-of-UTC-day state ({@code 23:59:59Z}),
 * using the latest eligible verified observation available at or before that boundary.
 */
public record DailyPricePoint(
        LocalDate utcDate,
        BigDecimal priceUsd,
        boolean actualObservation,
        Instant sourceObservedAt
) {
}
