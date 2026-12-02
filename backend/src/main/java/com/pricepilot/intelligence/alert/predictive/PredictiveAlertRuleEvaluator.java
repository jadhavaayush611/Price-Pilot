package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.forecast.evaluation.HorizonEvaluationResult;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.simulation.SimulationResult;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Pure deterministic evaluator for WU-08 predictive target-crossing alerts and
 * forecast-revision superseding (ADR-10).
 * <p>
 * <strong>Target-Crossing Semantics:</strong>
 * A predictive alert triggers iff:
 * <ul>
 *   <li>{@code forecastEligibility != INSUFFICIENT_DATA} ({@code N >= 3} distinct eligible UTC dates)</li>
 *   <li>{@code currentPrice > targetPrice} (item is not already at or below target today)</li>
 *   <li>{@code predictedPrice <= targetPrice} (inclusive equality boundary: forecast reaches or crosses target)</li>
 *   <li>If {@code minCalibratedDropProbability != null}, {@code timingDecision.probabilityCalibrated()}
 *       must be {@code true} and {@code dropProbability >= minCalibratedDropProbability}.</li>
 * </ul>
 * <p>
 * <strong>3% Forecast-Shift Superseding Formula:</strong>
 * {@code |newPredictedPrice - originalPredictedPrice| / originalPredictedPrice >= 0.03}
 * (scale 6, {@code HALF_UP}; returns {@code false} if {@code originalPredictedPrice <= 0} or null).
 * A timing-signal change independently qualifies for superseding; a new {@code forecastCycleId} alone does not.
 */
@Component
public class PredictiveAlertRuleEvaluator {

    public static final BigDecimal SUPERSEDE_SHIFT_THRESHOLD = new BigDecimal("0.03");

    public record PredictiveAlertCandidate(
            int horizonDays,
            BigDecimal targetPrice,
            BigDecimal currentPrice,
            BigDecimal predictedPrice,
            PurchaseSignal timingSignal,
            PurchaseSignalGenerator.ForecastEligibility forecastEligibility,
            CalibrationTier calibrationTier,
            CalibrationStatus probabilityCalibrationStatus,
            BigDecimal dropProbability,
            BigDecimal expectedSavings
    ) {}

    public PredictiveAlertCandidate evaluateTargetCrossing(
            BigDecimal targetPrice,
            HorizonEvaluationResult evaluation,
            SimulationResult simulation,
            PurchaseSignalGenerator.TimingDecision timingDecision,
            BigDecimal minCalibratedDropProbability) {
        if (targetPrice == null || targetPrice.compareTo(BigDecimal.ZERO) <= 0
                || evaluation == null || timingDecision == null) {
            return null;
        }
        if (timingDecision.forecastEligibility() == null
                || timingDecision.forecastEligibility() == PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA) {
            return null;
        }
        BigDecimal currentPrice = evaluation.currentOriginPrice();
        BigDecimal predictedPrice = evaluation.currentPointForecast();
        if (currentPrice == null || currentPrice.compareTo(BigDecimal.ZERO) <= 0
                || predictedPrice == null || predictedPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        // Predictive target-crossing: currently strictly above target, forecast <= target (inclusive)
        if (currentPrice.compareTo(targetPrice) <= 0 || predictedPrice.compareTo(targetPrice) > 0) {
            return null;
        }
        if (minCalibratedDropProbability != null) {
            if (!timingDecision.probabilityCalibrated()
                    || timingDecision.dropProbability() == null
                    || timingDecision.dropProbability().compareTo(minCalibratedDropProbability) < 0) {
                return null;
            }
        }

        CalibrationTier tier = simulation != null && simulation.calibrationTier() != null
                ? simulation.calibrationTier()
                : (evaluation.calibrationResult() != null && evaluation.calibrationResult().tier() != null
                ? evaluation.calibrationResult().tier()
                : CalibrationTier.TIER_3);

        CalibrationStatus probStatus = timingDecision.probabilityCalibrationStatus() != null
                ? timingDecision.probabilityCalibrationStatus()
                : CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;

        return new PredictiveAlertCandidate(
                evaluation.horizonDays(),
                targetPrice.setScale(2, RoundingMode.HALF_UP),
                currentPrice.setScale(2, RoundingMode.HALF_UP),
                predictedPrice.setScale(2, RoundingMode.HALF_UP),
                timingDecision.signal(),
                timingDecision.forecastEligibility(),
                tier,
                probStatus,
                timingDecision.probabilityCalibrated() ? timingDecision.dropProbability() : null,
                timingDecision.expectedSavings()
        );
    }

    /**
     * Evaluates whether a persisted alert must be superseded due to a forecast revision:
     * {@code |newPredictedPrice - originalPredictedPrice| / originalPredictedPrice >= 0.03}
     * OR {@code newTimingSignal != originalTimingSignal}.
     */
    public boolean shouldSupersede(
            BigDecimal originalPredictedPrice,
            String originalTimingSignal,
            BigDecimal newPredictedPrice,
            String newTimingSignal) {
        if (newTimingSignal != null && !Objects.equals(originalTimingSignal, newTimingSignal)) {
            return true;
        }
        if (originalPredictedPrice == null || originalPredictedPrice.compareTo(BigDecimal.ZERO) <= 0
                || newPredictedPrice == null || newPredictedPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        BigDecimal absDiff = newPredictedPrice.subtract(originalPredictedPrice).abs();
        // Exact comparison without premature rounding: |new - orig| >= 0.03 * orig
        return absDiff.compareTo(originalPredictedPrice.multiply(SUPERSEDE_SHIFT_THRESHOLD)) >= 0;
    }
}
