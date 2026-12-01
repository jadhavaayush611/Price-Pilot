package com.pricepilot.collection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Validated, USD-normalized observation ready for idempotent persistence into {@code price_observations}.
 */
public record NormalizedPriceObservation(
        UUID id,
        UUID productId,
        UUID sellerId,
        String providerId,
        String sourceIdentifier,
        BigDecimal rawPrice,
        String rawCurrency,
        BigDecimal canonicalPrice,
        String canonicalCurrency,
        BigDecimal exchangeRate,
        String exchangeRateSource,
        Instant exchangeRateTimestamp,
        Instant observedAt,
        String provenanceType,
        String verificationStatus,
        String idempotencyKey,
        Instant createdAt
) {
}
