package com.pricepilot.forecast.evaluation;

import java.time.Instant;
import java.util.List;

/**
 * Operationalized ADR-05 distribution-shift monitor using two-sample Kolmogorov-Smirnov test
 * and variance ratio F = s^2_recent / s^2_calib with repeated-test false-positive guard.
 */
public final class DistributionShiftMonitor {

    public static final int ROLLING_WINDOW_SIZE = 30;
    public static final int MIN_WINDOW_SIZE = 15;

    public enum ShiftState {
        STABLE,
        SHIFT_WARNING,
        UNCALIBRATED_DISTRIBUTION_SHIFT,
        INSUFFICIENT_MONITORING_WINDOW
    }

    public record ShiftCheckResult(
            ShiftState state,
            int consecutiveFailures,
            double ksStatisticD,
            double ksPValue,
            double varianceRatioF,
            String triggerCondition,
            Instant evaluatedAt
    ) {
    }

    private int consecutiveBorderlineFailures = 0;
    private ShiftState currentState = ShiftState.STABLE;

    public ShiftCheckResult evaluateWindow(double[] baselineCalibResiduals, double[] recentEvalResiduals, Instant evaluatedAt) {
        if (baselineCalibResiduals == null || recentEvalResiduals == null
                || baselineCalibResiduals.length < MIN_WINDOW_SIZE
                || recentEvalResiduals.length < MIN_WINDOW_SIZE) {
            return new ShiftCheckResult(
                    ShiftState.INSUFFICIENT_MONITORING_WINDOW,
                    consecutiveBorderlineFailures,
                    Double.NaN,
                    Double.NaN,
                    Double.NaN,
                    "Window size < " + MIN_WINDOW_SIZE,
                    evaluatedAt
            );
        }

        double[] recent = recentEvalResiduals.length > ROLLING_WINDOW_SIZE
                ? java.util.Arrays.copyOfRange(recentEvalResiduals,
                recentEvalResiduals.length - ROLLING_WINDOW_SIZE, recentEvalResiduals.length)
                : recentEvalResiduals;

        StatisticalDiagnostics.KsTestResult ks =
                StatisticalDiagnostics.twoSampleKolmogorovSmirnov(baselineCalibResiduals, recent);
        double f = StatisticalDiagnostics.varianceRatio(recent, baselineCalibResiduals);

        boolean severeFailure = ks.pValue() < 0.01 || f > 3.0 || f < 0.33;
        boolean borderlineFailure = ks.pValue() < 0.05 || f > 2.0 || f < 0.5;

        if (severeFailure) {
            consecutiveBorderlineFailures++;
            currentState = ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT;
            return new ShiftCheckResult(
                    currentState,
                    consecutiveBorderlineFailures,
                    ks.statisticD(),
                    ks.pValue(),
                    f,
                    "SEVERE_SINGLE_FAILURE(p=" + ks.pValue() + ", F=" + f + ")",
                    evaluatedAt
            );
        }

        if (borderlineFailure) {
            consecutiveBorderlineFailures++;
            if (consecutiveBorderlineFailures >= 2) {
                currentState = ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT;
                return new ShiftCheckResult(
                        currentState,
                        consecutiveBorderlineFailures,
                        ks.statisticD(),
                        ks.pValue(),
                        f,
                        "TWO_CONSECUTIVE_FAILURES(p=" + ks.pValue() + ", F=" + f + ")",
                        evaluatedAt
                );
            }
            currentState = ShiftState.SHIFT_WARNING;
            return new ShiftCheckResult(
                    currentState,
                    consecutiveBorderlineFailures,
                    ks.statisticD(),
                    ks.pValue(),
                    f,
                    "SINGLE_BORDERLINE_WARNING(p=" + ks.pValue() + ", F=" + f + ")",
                    evaluatedAt
            );
        }

        consecutiveBorderlineFailures = 0;
        currentState = ShiftState.STABLE;
        return new ShiftCheckResult(
                currentState,
                0,
                ks.statisticD(),
                ks.pValue(),
                f,
                "NONE",
                evaluatedAt
        );
    }

    public ShiftCheckResult evaluateWindowsSequentially(
            double[] baselineCalibResiduals,
            List<double[]> nonOverlappingRecentWindows,
            Instant evaluatedAt) {
        ShiftCheckResult last = null;
        for (double[] window : nonOverlappingRecentWindows) {
            last = evaluateWindow(baselineCalibResiduals, window, evaluatedAt);
        }
        return last;
    }

    public void reset() {
        consecutiveBorderlineFailures = 0;
        currentState = ShiftState.STABLE;
    }

    public int getConsecutiveBorderlineFailures() {
        return consecutiveBorderlineFailures;
    }

    public ShiftState getCurrentState() {
        return currentState;
    }
}
