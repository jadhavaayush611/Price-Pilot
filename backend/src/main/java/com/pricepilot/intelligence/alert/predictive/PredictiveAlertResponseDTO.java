package com.pricepilot.intelligence.alert.predictive;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PredictiveAlertResponseDTO(
        UUID id,
        UUID userId,
        UUID productId,
        String productName,
        UUID watchlistId,
        int horizonDays,
        String forecastCycleId,
        BigDecimal targetPrice,
        BigDecimal currentPrice,
        BigDecimal predictedPrice,
        String timingSignal,
        String forecastEligibility,
        String calibrationTier,
        String probabilityCalibrationStatus,
        BigDecimal dropProbability,
        BigDecimal expectedSavings,
        PredictiveAlertStatus status,
        boolean read,
        Instant readAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static PredictiveAlertResponseDTO fromEntity(PredictiveAlertEntity e) {
        if (e == null) {
            return null;
        }
        return new PredictiveAlertResponseDTO(
                e.getId(),
                e.getUser() != null ? e.getUser().getId() : null,
                e.getProduct() != null ? e.getProduct().getId() : null,
                e.getProduct() != null ? e.getProduct().getName() : null,
                e.getWatchlist() != null ? e.getWatchlist().getId() : null,
                e.getHorizonDays(),
                e.getForecastCycleId(),
                e.getTargetPrice(),
                e.getCurrentPrice(),
                e.getPredictedPrice(),
                e.getTimingSignal(),
                e.getForecastEligibility(),
                e.getCalibrationTier(),
                e.getProbabilityCalibrationStatus(),
                e.getDropProbability(),
                e.getExpectedSavings(),
                e.getStatus(),
                e.isRead(),
                e.getReadAt(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }
}
