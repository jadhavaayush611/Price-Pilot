package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Implements ADR-05 Tier 1, Tier 2, and Tier 3 calibration, interval coverage validation (Claim A),
 * and decoupled Claim B drop-probability release gating.
 */
public final class CalibrationEngine {

    public static final int TIER_1_MIN = 30;
    public static final int TIER_2_MIN = 10;

    public static final double COVERAGE_80_MIN = 0.75;
    public static final double COVERAGE_80_MAX = 0.85;
    public static final double COVERAGE_95_MIN = 0.90;
    public static final double COVERAGE_95_MAX = 0.98;

    private CalibrationEngine() {
    }

    public static CalibrationTier determineTier(int mCalib, int mEval) {
        if (mCalib >= TIER_1_MIN && mEval >= TIER_1_MIN) {
            return CalibrationTier.TIER_1;
        }
        if (mCalib >= TIER_2_MIN && mEval >= TIER_2_MIN) {
            return CalibrationTier.TIER_2;
        }
        return CalibrationTier.TIER_3;
    }

    public static CalibrationResult calibrateAndValidate(
            BigDecimal currentPointForecast,
            BigDecimal currentOriginPrice,
            List<ResidualPoint> calibResiduals,
            List<ResidualPoint> evalResiduals,
            Instant evaluatedAt) {
        int mCalib = calibResiduals == null ? 0 : calibResiduals.size();
        int mEval = evalResiduals == null ? 0 : evalResiduals.size();
        CalibrationTier tier = determineTier(mCalib, mEval);

        if (tier == CalibrationTier.TIER_3) {
            return new CalibrationResult(
                    CalibrationTier.TIER_3,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                    mCalib,
                    mEval,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            );
        }

        double[] calibValues = toDoubleArray(calibResiduals);
        double[] evalValues = toDoubleArray(evalResiduals);

        DistributionShiftMonitor shiftMonitor = new DistributionShiftMonitor();
        DistributionShiftMonitor.ShiftCheckResult shiftResult =
                shiftMonitor.evaluateWindow(calibValues, evalValues, evaluatedAt);

        if (shiftResult.state() == DistributionShiftMonitor.ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT) {
            return new CalibrationResult(
                    tier,
                    CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                    CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                    CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                    mCalib,
                    mEval,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    shiftResult
            );
        }

        if (tier == CalibrationTier.TIER_2) {
            StatisticalDiagnostics.ShapiroWilkResult sw = StatisticalDiagnostics.shapiroWilk(calibValues);
            int maxLag = Math.min(5, Math.max(1, calibValues.length / 3));
            StatisticalDiagnostics.LjungBoxResult lb = StatisticalDiagnostics.ljungBox(calibValues, maxLag);

            if (sw.pValue() <= 0.05 || lb.pValue() <= 0.05) {
                return new CalibrationResult(
                        CalibrationTier.TIER_2,
                        CalibrationStatus.UNCALIBRATED_DIAGNOSTIC_FAILURE,
                        CalibrationStatus.UNCALIBRATED_DIAGNOSTIC_FAILURE,
                        CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE,
                        mCalib,
                        mEval,
                        null,
                        null,
                        null,
                        null,
                        null, // Tier 2 strictly suppresses dropProbability
                        null,
                        sw,
                        lb,
                        shiftResult
                );
            }

            double mean = StatisticalDiagnostics.sampleMean(calibValues);
            double sd = Math.sqrt(StatisticalDiagnostics.sampleVariance(calibValues));
            int df = mCalib - 1;
            double seScale = sd * Math.sqrt(1.0 + 1.0 / mCalib);
            double t80 = StatisticalDiagnostics.studentTQuantile(df, 0.90);
            double t95 = StatisticalDiagnostics.studentTQuantile(df, 0.975);

            PredictionInterval i80 = buildInterval(0.80, currentPointForecast, mean - t80 * seScale, mean + t80 * seScale);
            PredictionInterval i95 = buildInterval(0.95, currentPointForecast, mean - t95 * seScale, mean + t95 * seScale);

            double cov80 = computeEmpiricalCoverage(evalResiduals, mean - t80 * seScale, mean + t80 * seScale);
            double cov95 = computeEmpiricalCoverage(evalResiduals, mean - t95 * seScale, mean + t95 * seScale);

            return new CalibrationResult(
                    CalibrationTier.TIER_2,
                    CalibrationStatus.PROVISIONAL_PARAMETRIC,
                    CalibrationStatus.PROVISIONAL_PARAMETRIC,
                    CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE,
                    mCalib,
                    mEval,
                    i80,
                    i95,
                    cov80,
                    cov95,
                    null, // Tier 2 strictly suppresses dropProbability
                    null,
                    sw,
                    lb,
                    shiftResult
            );
        }

        // TIER 1: Empirical Quantile Intervals & Claim B 5-Criteria Gate
        double q10 = StatisticalDiagnostics.empiricalQuantile(calibValues, 0.10);
        double q90 = StatisticalDiagnostics.empiricalQuantile(calibValues, 0.90);
        double q025 = StatisticalDiagnostics.empiricalQuantile(calibValues, 0.025);
        double q975 = StatisticalDiagnostics.empiricalQuantile(calibValues, 0.975);

        PredictionInterval i80 = buildInterval(0.80, currentPointForecast, q10, q90);
        PredictionInterval i95 = buildInterval(0.95, currentPointForecast, q025, q975);

        double cov80 = computeEmpiricalCoverage(evalResiduals, q10, q90);
        double cov95 = computeEmpiricalCoverage(evalResiduals, q025, q975);
        boolean coverageValid = cov80 >= COVERAGE_80_MIN && cov80 <= COVERAGE_80_MAX
                && cov95 >= COVERAGE_95_MIN && cov95 <= COVERAGE_95_MAX;
        CalibrationStatus intervalStatus = coverageValid ? CalibrationStatus.CALIBRATED : CalibrationStatus.UNCALIBRATED;

        // Claim B: Drop-Probability Evaluation on frozen D_eval
        List<Double> probs = new ArrayList<>(mEval);
        List<Integer> outcomes = new ArrayList<>(mEval);
        for (ResidualPoint ep : evalResiduals) {
            double threshold = ep.originPrice().subtract(ep.predictedPrice()).doubleValue();
            double pHat = BrierEceGateEvaluator.computeEcdfDropProbability(calibValues, threshold);
            int realizedDrop = ep.actualPrice().compareTo(ep.originPrice()) < 0 ? 1 : 0;
            probs.add(pHat);
            outcomes.add(realizedDrop);
        }

        BrierEceGateEvaluator.GateEvaluationResult gateResult = BrierEceGateEvaluator.evaluate(probs, outcomes);
        BigDecimal releasedDropProb = null;
        if (gateResult.released() && currentOriginPrice != null && currentPointForecast != null) {
            double currentThreshold = currentOriginPrice.subtract(currentPointForecast).doubleValue();
            releasedDropProb = BigDecimal.valueOf(
                    BrierEceGateEvaluator.computeEcdfDropProbability(calibValues, currentThreshold))
                    .setScale(4, RoundingMode.HALF_UP);
        }

        CalibrationStatus overallStatus = coverageValid ? gateResult.status() : CalibrationStatus.UNCALIBRATED;
        if (coverageValid && gateResult.released()) {
            overallStatus = CalibrationStatus.CALIBRATED;
        }

        return new CalibrationResult(
                CalibrationTier.TIER_1,
                overallStatus,
                intervalStatus,
                gateResult.status(),
                mCalib,
                mEval,
                i80,
                i95,
                cov80,
                cov95,
                releasedDropProb,
                gateResult,
                null,
                null,
                shiftResult
        );
    }

    private static PredictionInterval buildInterval(
            double nominal, BigDecimal pointForecast, double lowerOffset, double upperOffset) {
        if (pointForecast == null) {
            return null;
        }
        BigDecimal lower = pointForecast.add(BigDecimal.valueOf(lowerOffset))
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal upper = pointForecast.add(BigDecimal.valueOf(upperOffset))
                .max(lower)
                .setScale(2, RoundingMode.HALF_UP);
        return new PredictionInterval(nominal, lower, upper);
    }

    private static double computeEmpiricalCoverage(
            List<ResidualPoint> evalResiduals, double lowerOffset, double upperOffset) {
        int inside = 0;
        for (ResidualPoint ep : evalResiduals) {
            BigDecimal low = ep.predictedPrice().add(BigDecimal.valueOf(lowerOffset));
            BigDecimal high = ep.predictedPrice().add(BigDecimal.valueOf(upperOffset));
            if (ep.actualPrice().compareTo(low) >= 0 && ep.actualPrice().compareTo(high) <= 0) {
                inside++;
            }
        }
        return (double) inside / evalResiduals.size();
    }

    private static double[] toDoubleArray(List<ResidualPoint> residuals) {
        double[] arr = new double[residuals.size()];
        for (int i = 0; i < residuals.size(); i++) {
            arr[i] = residuals.get(i).residual().doubleValue();
        }
        return arr;
    }
}
