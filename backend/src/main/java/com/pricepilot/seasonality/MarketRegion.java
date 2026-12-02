package com.pricepilot.seasonality;

import java.util.Locale;

/**
 * Explicit market region for shopping event calendars and empirical seasonality estimation.
 * Never inferred from currency or user preferences.
 */
public enum MarketRegion {
    US,
    IN,
    GLOBAL;

    public static MarketRegion parseStrict(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("region must not be blank");
        }
        try {
            return MarketRegion.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported region '" + raw + "'. Allowed: US, IN, GLOBAL");
        }
    }
}
