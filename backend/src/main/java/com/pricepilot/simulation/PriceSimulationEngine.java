package com.pricepilot.simulation;

import com.pricepilot.forecast.evaluation.*;
import com.pricepilot.priceobservation.PriceObservationEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Distribution-grounded price simulation engine implementing ADR-08.
 * <p>
 * <strong>Residual Sign Convention (WU-05):</strong>
 * {@link ResidualPoint#residual()} is defined as {@code e = Y - Y_hat} (actual minus predicted).
 * Therefore, for a horizon-{@code h} point forecast {@code Y_hat} and calibration residual {@code e_i},
 * the empirical outcome is {@code Y_i = max(0, Y_hat + e_i)}. A price drop below {@code P_current}
 * occurs iff {@code Y_hat + e_i < P_current}, i.e. {@code e_i < P_current - Y_hat}.
 * <p>
 * <strong>Decoupled Release Policy:</strong>
 * <ul>
 *   <li><b>Drop Probability:</b> Requires Tier 1 ({@code M_calib >= 30 && M_eval >= 30}),
 *       no distribution shift, and Claim B 5-criteria Brier/ECE gate passed. Otherwise {@code null}.</li>
 *   <li><b>Expected Savings:</b> Computed via partial expectation integration over the Tier 1
 *       empirical residual distribution whenever Tier 1 sample size, non-shift, and Claim A
 *       interval coverage ({@code CALIBRATED}) pass, even if Claim B fails (status preserves
 *       {@code PROVISIONAL_PARAMETRIC} when Claim B failed vs {@code CALIBRATED} when both pass).</li>
 *   <li><b>Potential Upward Exposure:</b> {@code max(0, forecast95Upper - currentPrice)} whenever
 *       {@code interval95} is present and {@code intervalCoverageStatus} is {@code CALIBRATED}
 *       or {@code PROVISIONAL_PARAMETRIC}.</li>
 * </ul>
 */
@Component
public class PriceSimulationEngine {

    /**
     * Counts distinct UTC calendar dates across ADR-17 eligible genuine observations
     * ({@code provenanceType != 'SIMULATED' && verificationStatus == 'VERIFIED'}).
     */
    public static int countEligibleDistinctUtcDates(List<PriceObservationEntity> observations) {
        if (observations == null || observations.isEmpty()) {
            return 0;
        }
        return (int) observations.stream()
                .filter(Objects::nonNull)
                .filter(o -> o.getObservedAt() != null
                        && !"SIMULATED".equalsIgnoreCase(o.getProvenanceType())
                        && "VERIFIED".equalsIgnoreCase(o.getVerificationStatus()))
                .map(o -> o.getObservedAt().atZone(ZoneOffset.UTC).toLocalDate())
                .distinct()
                .count();
    }

    public SimulationResult simulate(HorizonEvaluationResult evaluation) {
        if (evaluation == null) {
            return new SimulationResult(
                    null, null, 0, null, null, null,
                    CalibrationTier.TIER_3,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    0, 0,
                    null, null, ExpectedSavingsStatus.SUPPRESSED,
                    null, CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    "No horizon evaluation result available",
                    Instant.now()
            );
        }

        return simulate(
                evaluation.productId(),
                evaluation.sellerId(),
                evaluation.horizonDays(),
                evaluation.currentOriginPrice(),
                evaluation.currentPointForecast(),
                evaluation.calibrationResult(),
                evaluation.calibrationResiduals(),
                evaluation.evaluatedAt() != null ? evaluation.evaluatedAt() : Instant.now()
        );
    }

    public SimulationResult simulate(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            BigDecimal currentPrice,
            BigDecimal pointForecast,
            CalibrationResult calibration,
            List<ResidualPoint> calibrationResiduals,
            Instant simulatedAt) {
        Instant timestamp = simulatedAt != null ? simulatedAt : Instant.now();

        if (calibration == null) {
            return new SimulationResult(
                    productId, sellerId, horizonDays, currentPrice, pointForecast, null,
                    CalibrationTier.TIER_3,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    0, 0,
                    null, null, ExpectedSavingsStatus.SUPPRESSED,
                    null, CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    "Calibration result unavailable",
                    timestamp
            );
        }

        CalibrationTier tier = calibration.tier() != null ? calibration.tier() : CalibrationTier.TIER_3;
        CalibrationStatus probStatus = calibration.probabilityCalibrationStatus() != null
                ? calibration.probabilityCalibrationStatus()
                : CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;
        CalibrationStatus intervalStatus = calibration.intervalCoverageStatus() != null
                ? calibration.intervalCoverageStatus()
                : CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;
        CalibrationStatus overallStatus = calibration.calibrationStatus() != null
                ? calibration.calibrationStatus()
                : CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;

        // 1. Potential Upward Price Exposure: decoupled from Claim B, uses intervalCoverageStatus
        BigDecimal forecast95Upper = calibration.interval95() != null ? calibration.interval95().upperBound() : null;
        BigDecimal upwardExposure = null;
        CalibrationStatus upwardStatus = intervalStatus;

        boolean intervalUsable = intervalStatus == CalibrationStatus.CALIBRATED
                || intervalStatus == CalibrationStatus.PROVISIONAL_PARAMETRIC;
        if (intervalUsable && forecast95Upper != null && currentPrice != null && currentPrice.compareTo(BigDecimal.ZERO) > 0) {
            upwardExposure = forecast95Upper.subtract(currentPrice)
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
        } else if (!intervalUsable) {
            forecast95Upper = null;
        } else {
            upwardStatus = CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;
        }

        // 2. Horizon-isolated calibration residual pool (never evaluation residuals)
        List<ResidualPoint> horizonCalibResiduals = calibrationResiduals == null
                ? List.of()
                : calibrationResiduals.stream()
                        .filter(Objects::nonNull)
                        .filter(r -> r.horizonDays() == horizonDays && r.residual() != null)
                        .toList();

        int mCalib = calibration.calibrationSampleCount();
        int mEval = calibration.evaluationSampleCount();

        boolean shiftBlocked = calibration.distributionShiftResult() != null
                && calibration.distributionShiftResult().state() == DistributionShiftMonitor.ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT;
        boolean validPrices = currentPrice != null && currentPrice.compareTo(BigDecimal.ZERO) > 0 && pointForecast != null;
        boolean tier1ResidualsAvailable = tier == CalibrationTier.TIER_1
                && mCalib >= CalibrationEngine.TIER_1_MIN
                && mEval >= CalibrationEngine.TIER_1_MIN
                && horizonCalibResiduals.size() >= CalibrationEngine.TIER_1_MIN;

        // 3. Expected Savings: decoupled from Claim B; requires Tier 1 + non-shift + Claim A CALIBRATED interval
        BigDecimal expectedSavings = null;
        ExpectedSavingsStatus savingsStatus;
        if (shiftBlocked || !tier1ResidualsAvailable || !validPrices || intervalStatus != CalibrationStatus.CALIBRATED) {
            savingsStatus = ExpectedSavingsStatus.SUPPRESSED;
        } else {
            BigDecimal totalSavings = BigDecimal.ZERO;
            for (ResidualPoint rp : horizonCalibResiduals) {
                BigDecimal simulatedPrice = pointForecast.add(rp.residual()).max(BigDecimal.ZERO);
                BigDecimal saving = currentPrice.subtract(simulatedPrice).max(BigDecimal.ZERO);
                totalSavings = totalSavings.add(saving);
            }
            expectedSavings = totalSavings
                    .divide(BigDecimal.valueOf(horizonCalibResiduals.size()), 4, RoundingMode.HALF_UP)
                    .setScale(2, RoundingMode.HALF_UP);
            boolean claimBPassed = calibration.claimBGateResult() != null
                    && calibration.claimBGateResult().released()
                    && probStatus == CalibrationStatus.CALIBRATED;
            savingsStatus = claimBPassed
                    ? ExpectedSavingsStatus.VALIDATED_EMPIRICAL
                    : ExpectedSavingsStatus.EMPIRICAL_UNVALIDATED_PROBABILITY;
        }

        // 4. Drop Probability: strictly requires Tier 1 + non-shift + Claim B gate passed
        boolean gateReleased = calibration.claimBGateResult() != null && calibration.claimBGateResult().released();
        BigDecimal dropProbability = null;
        CalibrationStatus resolvedProbStatus = probStatus;

        if (tier1ResidualsAvailable && gateReleased && !shiftBlocked && probStatus == CalibrationStatus.CALIBRATED && validPrices) {
            double[] calibArray = new double[horizonCalibResiduals.size()];
            for (int i = 0; i < horizonCalibResiduals.size(); i++) {
                calibArray[i] = horizonCalibResiduals.get(i).residual().doubleValue();
            }
            double threshold = currentPrice.subtract(pointForecast).doubleValue();
            double rawProb = BrierEceGateEvaluator.computeEcdfDropProbability(calibArray, threshold);
            dropProbability = BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, rawProb)))
                    .setScale(4, RoundingMode.HALF_UP);
            resolvedProbStatus = CalibrationStatus.CALIBRATED;
        } else {
            if (tier == CalibrationTier.TIER_3 && resolvedProbStatus == CalibrationStatus.CALIBRATED) {
                resolvedProbStatus = CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;
            } else if (tier == CalibrationTier.TIER_2 && resolvedProbStatus == CalibrationStatus.CALIBRATED) {
                resolvedProbStatus = CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE;
            } else if (shiftBlocked) {
                resolvedProbStatus = CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT;
            } else if (!gateReleased && resolvedProbStatus == CalibrationStatus.CALIBRATED) {
                resolvedProbStatus = CalibrationStatus.UNCALIBRATED_METRIC_FAILURE;
            } else if (horizonCalibResiduals.size() < CalibrationEngine.TIER_1_MIN && resolvedProbStatus == CalibrationStatus.CALIBRATED) {
                resolvedProbStatus = CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;
            }
        }

        String reason = dropProbability != null
                ? "Tier 1 ECDF simulation released (M_calib=" + horizonCalibResiduals.size() + ", M_eval=" + mEval + ")"
                : (expectedSavings != null
                ? "Expected savings computed from Tier 1 empirical distribution; drop probability suppressed (" + resolvedProbStatus + ")"
                : "Drop probability and expected savings suppressed (" + resolvedProbStatus + ")");

        return new SimulationResult(
                productId, sellerId, horizonDays, currentPrice, pointForecast, forecast95Upper,
                tier, overallStatus, intervalStatus, resolvedProbStatus,
                mCalib, mEval,
                dropProbability, expectedSavings, savingsStatus,
                upwardExposure, upwardStatus,
                reason,
                timestamp
        );
    }
}
