package com.pricepilot.seasonality;

import java.math.BigDecimal;

/**
 * Auditable result of empirical seasonality estimation for a category and region.
 * When any ADR-07 gate fails, {@code estimatedDiscountPercent} is strictly {@code 0.00}.
 */
public record SeasonalityImpactResult(
        String category,
        MarketRegion region,
        int eligibleOccurrenceCount,
        BigDecimal meanEffectPercent,
        BigDecimal estimatedDiscountPercent,
        Double rawPValue,
        Double bhAdjustedQValue,
        SeasonalityImpactStatus status,
        String statusReason
) {
}
