package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;

/**
 * Calibration outcome for a single horizon {@code h} combining interval coverage validation (Claim A)
 * and independent 5-criteria drop-probability validation (Claim B).
 */
public record CalibrationResult(
        CalibrationTier tier,
        CalibrationStatus calibrationStatus,
        CalibrationStatus intervalCoverageStatus,
        CalibrationStatus probabilityCalibrationStatus,
        int calibrationSampleCount,
        int evaluationSampleCount,
        PredictionInterval interval80,
        PredictionInterval interval95,
        Double observedCoverage80,
        Double observedCoverage95,
        BigDecimal dropProbability,
        BrierEceGateEvaluator.GateEvaluationResult claimBGateResult,
        StatisticalDiagnostics.ShapiroWilkResult shapiroWilkResult,
        StatisticalDiagnostics.LjungBoxResult ljungBoxResult,
        DistributionShiftMonitor.ShiftCheckResult distributionShiftResult
) {
}
