package com.pricepilot.collection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Raw observation DTO emitted by {@link PriceCollectionAdapter} implementations prior to
 * normalization and validation. Named distinctly from {@code com.pricepilot.intelligence.analytics.model.RawPriceObservation}.
 */
public record CollectedPriceObservation(
        UUID productId,
        UUID sellerId,
        String providerId,
        String sourceIdentifier,
        BigDecimal rawPrice,
        String rawCurrency,
        Instant observedAt,
        String provenanceType,
        String verificationStatus
) {
}
