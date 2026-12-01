package com.pricepilot.collection;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Bounded, validated request context passed to {@link PriceCollectionAdapter} implementations.
 */
public record CollectionQueryContext(
        List<UUID> productIds,
        List<UUID> sellerIds,
        Instant referenceTime,
        int observationDays
) {
    public static final int MAX_PRODUCT_IDS = 500;
    public static final int MAX_OBSERVATION_DAYS = 30;

    public CollectionQueryContext {
        if (productIds == null || productIds.isEmpty()) {
            throw new IllegalArgumentException("productIds must not be null or empty");
        }
        if (productIds.size() > MAX_PRODUCT_IDS) {
            throw new IllegalArgumentException("productIds size must not exceed " + MAX_PRODUCT_IDS);
        }
        if (productIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("productIds must not contain null entries");
        }
        productIds = List.copyOf(productIds);

        if (sellerIds == null) {
            sellerIds = List.of();
        } else {
            if (sellerIds.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("sellerIds must not contain null entries");
            }
            sellerIds = List.copyOf(sellerIds);
        }

        if (referenceTime == null) {
            throw new IllegalArgumentException("referenceTime must not be null");
        }
        referenceTime = referenceTime.truncatedTo(ChronoUnit.SECONDS);

        if (observationDays < 1 || observationDays > MAX_OBSERVATION_DAYS) {
            throw new IllegalArgumentException("observationDays must be between 1 and " + MAX_OBSERVATION_DAYS);
        }
    }
}
