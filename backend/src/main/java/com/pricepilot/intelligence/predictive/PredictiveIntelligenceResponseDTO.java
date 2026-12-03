package com.pricepilot.intelligence.predictive;

import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.forecast.evaluation.ForecastModelType;
import com.pricepilot.forecast.evaluation.PredictionInterval;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.seasonality.SeasonalityResponseDTO;
import com.pricepilot.simulation.ExpectedSavingsStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Composite predictive intelligence payload for {@code GET /api/v1/intelligence/predictive/{productId}} (WU-10).
 * <p>
 * <strong>Seller-filtering semantics:</strong> When {@code sellerId} is supplied, {@code historicalObservations},
 * {@code dailyResampledSeries}, and {@code horizons} are filtered strictly to that seller's eligible observations.
 * {@code purchaseSignal} and {@code timingDecision} remain product-wide because {@code PriceAnalyticsService}
 * operates at the product level without a seller-specific overload.
 */
public record PredictiveIntelligenceResponseDTO(
        UUID productId,
        String productName,
        String category,
        UUID sellerId,
        String currency,
        PurchaseSignalGenerator.ForecastEligibility forecastEligibility,
        int genuineObservationCount,
        int distinctGenuineDays,
        long longestGapDays,
        boolean discontinuous,
        boolean stale,
        Instant latestGenuineObservedAt,
        List<HistoricalObservationDTO> historicalObservations,
        List<DailyResampledPointDTO> dailyResampledSeries,
        List<HorizonForecastDTO> horizons,
        PurchaseSignal purchaseSignal,
        PurchaseSignalGenerator.TimingDecision timingDecision,
        SeasonalityMetadataDTO seasonality,
        Instant generatedAt
) {

    public record HistoricalObservationDTO(
            UUID id,
            UUID sellerId,
            Instant observedAt,
            BigDecimal rawPrice,
            String rawCurrency,
            BigDecimal canonicalPrice,
            String canonicalCurrency,
            String provenanceType,
            String verificationStatus
    ) {
    }

    public record DailyResampledPointDTO(
            LocalDate utcDate,
            BigDecimal priceUsd,
            boolean genuineObservation,
            Instant sourceObservedAt
    ) {
    }

    public record TrajectoryPointDTO(
            int dayOffset,
            LocalDate utcDate,
            BigDecimal predictedPriceUsd
    ) {
    }

    public record HorizonForecastDTO(
            int horizonDays,
            PurchaseSignalGenerator.ForecastEligibility forecastEligibility,
            ForecastModelType selectedModel,
            BigDecimal currentOriginPrice,
            BigDecimal pointForecast,
            List<TrajectoryPointDTO> trajectoryPoints,
            PredictionInterval interval80,
            PredictionInterval interval95,
            CalibrationTier calibrationTier,
            CalibrationStatus overallCalibrationStatus,
            CalibrationStatus intervalCoverageStatus,
            CalibrationStatus probabilityCalibrationStatus,
            int calibrationSampleCount,
            int evaluationSampleCount,
            BigDecimal dropProbability,
            BigDecimal expectedSavings,
            ExpectedSavingsStatus expectedSavingsStatus,
            BigDecimal potentialUpwardExposure,
            CalibrationStatus upwardExposureStatus,
            String statusReason
    ) {
    }

    public record SeasonalityMetadataDTO(
            String status,
            SeasonalityResponseDTO data
    ) {
        public static SeasonalityMetadataDTO available(SeasonalityResponseDTO data) {
            return new SeasonalityMetadataDTO("AVAILABLE", data);
        }

        public static SeasonalityMetadataDTO unavailable() {
            return new SeasonalityMetadataDTO("UNAVAILABLE", null);
        }
    }
}
