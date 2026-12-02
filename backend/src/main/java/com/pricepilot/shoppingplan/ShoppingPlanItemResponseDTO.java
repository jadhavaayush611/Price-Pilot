package com.pricepilot.shoppingplan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ShoppingPlanItemResponseDTO(
        UUID id,
        UUID planId,
        UUID productId,
        String productName,
        ShoppingPlanItemStatus status,
        int quantity,
        BigDecimal targetPrice,
        BigDecimal snapshotCurrentPrice,
        BigDecimal snapshotPredictedPrice,
        BigDecimal expectedSavings,
        BigDecimal dropProbability,
        String timingSignal,
        String probabilityCalibrationStatus,
        String forecastEligibility,
        String currency,
        Instant purchasedAt,
        Instant removedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static ShoppingPlanItemResponseDTO fromEntity(ShoppingPlanItemEntity e) {
        if (e == null) {
            return null;
        }
        return new ShoppingPlanItemResponseDTO(
                e.getId(),
                e.getPlan() != null ? e.getPlan().getId() : null,
                e.getProduct() != null ? e.getProduct().getId() : null,
                e.getProduct() != null ? e.getProduct().getName() : null,
                e.getStatus(),
                e.getQuantity() != null ? e.getQuantity() : 1,
                e.getTargetPrice(),
                e.getSnapshotCurrentPrice(),
                e.getSnapshotPredictedPrice(),
                e.getExpectedSavings(),
                e.getDropProbability(),
                e.getTimingSignal(),
                e.getProbabilityCalibrationStatus(),
                e.getForecastEligibility(),
                e.getCurrency(),
                e.getPurchasedAt(),
                e.getRemovedAt(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }
}
