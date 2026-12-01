package com.pricepilot.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Forecast response contract per WU-04 / ADR-05 / ADR-08 / ADR-17.
 * Unearned predictive metrics ({@code predictedPrice}, {@code buyConfidenceScore},
 * {@code uncertaintyInterval}, {@code reliabilityScore}) remain {@code null}
 * unless independently calibrated and approved.
 */
public record ForecastResult(
        UUID productId,
        UUID sellerId,
        int horizonDays,
        long eligibleObservationCount,
        ForecastStatus status,
        ForecastMethod method,
        BigDecimal percentageChange,
        BigDecimal predictedPrice,
        BigDecimal buyConfidenceScore,
        BigDecimal uncertaintyInterval,
        BigDecimal reliabilityScore,
        String freshnessStatus,
        boolean seriesDiscontinuous,
        String statusReason,
        Instant generatedAt
) {
}
