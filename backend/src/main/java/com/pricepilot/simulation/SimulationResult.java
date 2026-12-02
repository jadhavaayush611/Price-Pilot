package com.pricepilot.simulation;

import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Auditable output of {@link PriceSimulationEngine} for a single product, seller, and horizon (ADR-08).
 * <p>
 * {@code dropProbability} is strictly {@code null} unless Tier 1 sample requirements
 * ({@code M_calib >= 30 && M_eval >= 30}) and all 5 Claim B Brier/ECE validation gates pass
 * without distribution shift.
 * <p>
 * {@code expectedSavings} is decoupled from Claim B probability calibration: it is computed via
 * partial expectation integration over the empirical residual distribution whenever Tier 1 sample
 * size, non-shift, and Claim A interval coverage ({@code CALIBRATED}) pass, even if Claim B fails.
 */
public record SimulationResult(
        UUID productId,
        UUID sellerId,
        int horizonDays,
        BigDecimal currentPrice,
        BigDecimal pointForecast,
        BigDecimal forecast95Upper,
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
        String statusReason,
        Instant simulatedAt
) {
}
