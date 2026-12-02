package com.pricepilot.seasonality;

/**
 * Outcome status for empirical seasonality estimation under ADR-07.
 */
public enum SeasonalityImpactStatus {
    ESTIMATED_DISCOUNT,
    INSUFFICIENT_OCCURRENCES,
    NON_DISCOUNT_DIRECTION,
    STATISTICALLY_INSIGNIFICANT,
    FDR_NOT_SIGNIFICANT,
    EFFECT_BELOW_THRESHOLD
}
