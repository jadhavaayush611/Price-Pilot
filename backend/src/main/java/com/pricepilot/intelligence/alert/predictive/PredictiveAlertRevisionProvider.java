package com.pricepilot.intelligence.alert.predictive;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Provides the latest authoritative forecast snapshot for a product/horizon so
 * {@link PredictiveOutboxRecoverySweeper} can evaluate Step 2 superseding.
 */
public interface PredictiveAlertRevisionProvider {

    record ForecastRevisionSnapshot(
            String forecastCycleId,
            BigDecimal predictedPrice,
            String timingSignal
    ) {}

    Optional<ForecastRevisionSnapshot> findLatestRevision(UUID productId, int horizonDays);
}
