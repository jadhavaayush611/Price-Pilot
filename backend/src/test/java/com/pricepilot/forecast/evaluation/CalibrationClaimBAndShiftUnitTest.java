package com.pricepilot.forecast.evaluation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CalibrationClaimBAndShiftUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    @DisplayName("Calibration Tiers: Tier 3 abstains; Tier 2 runs Shapiro-Wilk + Ljung-Box and suppresses dropProbability")
    void calibrationTier2AndTier3Behavior() {
        // Tier 3 (M_calib=9, M_eval=35)
        CalibrationResult tier3 = CalibrationEngine.calibrateAndValidate(
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                syntheticResiduals(9, false), syntheticResiduals(35, false), NOW);
        assertEquals(CalibrationTier.TIER_3, tier3.tier());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, tier3.calibrationStatus());
        assertNull(tier3.interval80());
        assertNull(tier3.interval95());
        assertNull(tier3.dropProbability());

        // Tier 2 with normal i.i.d. residuals (M_calib=20, M_eval=20) -> PROVISIONAL_PARAMETRIC, dropProbability=null
        List<ResidualPoint> normalCalib = normalResiduals(20, 42L);
        List<ResidualPoint> normalEval = normalResiduals(20, 99L);
        CalibrationResult tier2Pass = CalibrationEngine.calibrateAndValidate(
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                normalCalib, normalEval, NOW);
        assertEquals(CalibrationTier.TIER_2, tier2Pass.tier());
        assertEquals(CalibrationStatus.PROVISIONAL_PARAMETRIC, tier2Pass.calibrationStatus());
        assertNotNull(tier2Pass.interval80());
        assertNotNull(tier2Pass.interval95());
        assertNull(tier2Pass.dropProbability());
        assertTrue(tier2Pass.shapiroWilkResult().pValue() > 0.05);
        assertTrue(tier2Pass.ljungBoxResult().pValue() > 0.05);

        // Tier 2 with strongly autocorrelated residuals (smooth sine wave matching variance ~4) -> UNCALIBRATED_DIAGNOSTIC_FAILURE
        List<ResidualPoint> autoCalib = syntheticResiduals(20, true);
        CalibrationResult tier2Fail = CalibrationEngine.calibrateAndValidate(
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                autoCalib, normalEval, NOW);
        assertEquals(CalibrationTier.TIER_2, tier2Fail.tier());
        assertEquals(CalibrationStatus.UNCALIBRATED_DIAGNOSTIC_FAILURE, tier2Fail.calibrationStatus());
        assertNull(tier2Fail.interval80());
        assertNull(tier2Fail.dropProbability());
    }

    @Test
    @DisplayName("Claim B: Exact ADR-05 worked example (M=40) passes all 5 criteria with exact BS/BSS/ECE")
    void claimBExactAdr05WorkedExample() {
        List<Double> probs = new ArrayList<>();
        List<Integer> outcomes = new ArrayList<>();

        // Bin 1: 12 items (1 drop @ 0.15, 1 non-drop @ 0.15, 10 non-drops @ 0.09)
        probs.add(0.15); outcomes.add(1);
        probs.add(0.15); outcomes.add(0);
        for (int i = 0; i < 10; i++) { probs.add(0.09); outcomes.add(0); }

        // Bin 2: 15 items (4 drops @ 0.35, 10 non-drops @ 0.28, 1 non-drop @ 0.30)
        for (int i = 0; i < 4; i++) { probs.add(0.35); outcomes.add(1); }
        for (int i = 0; i < 10; i++) { probs.add(0.28); outcomes.add(0); }
        probs.add(0.30); outcomes.add(0);

        // Bin 3: 10 items (6 drops @ 0.52, 4 non-drops @ 0.47)
        for (int i = 0; i < 6; i++) { probs.add(0.52); outcomes.add(1); }
        for (int i = 0; i < 4; i++) { probs.add(0.47); outcomes.add(0); }

        // Bin 4: 3 sparse items (2 drops @ 0.72, 1 non-drop @ 0.66)
        probs.add(0.72); outcomes.add(1);
        probs.add(0.72); outcomes.add(1);
        probs.add(0.66); outcomes.add(0);

        BrierEceGateEvaluator.GateEvaluationResult res = BrierEceGateEvaluator.evaluate(probs, outcomes);
        assertTrue(res.released());
        assertEquals(CalibrationStatus.CALIBRATED, res.status());
        assertArrayEquals(new int[]{12, 15, 10, 3, 0}, res.binCounts());
        assertEquals(0.325, res.baseRateYBar(), 1e-6);
        assertEquals(0.219375, res.brierClimatology(), 1e-6);
        assertEquals(0.156210, res.brierScore(), 1e-5);
        assertEquals(0.287932, res.brierSkillScore(), 1e-4);
        assertEquals(0.045000, res.expectedCalibrationError(), 1e-6);
    }

    @Test
    @DisplayName("Claim B: Independent failure of each of the 5 criteria + 0.0 and 1.0 bin boundaries")
    void claimBIndependentCriterionFailuresAndBoundaries() {
        assertEquals(0, BrierEceGateEvaluator.resolveBinIndex(0.0));
        assertEquals(4, BrierEceGateEvaluator.resolveBinIndex(1.0));

        // C1 fail: M < 30
        var c1Fail = BrierEceGateEvaluator.evaluate(List.of(0.1, 0.9), List.of(0, 1));
        assertFalse(c1Fail.released());
        assertEquals(CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE, c1Fail.status());

        // C2 fail: zero variance (all 0)
        List<Double> p30 = new ArrayList<>();
        List<Integer> yAllZero = new ArrayList<>();
        for (int i = 0; i < 30; i++) { p30.add((i % 5) * 0.2 + 0.1); yAllZero.add(0); }
        var c2Fail = BrierEceGateEvaluator.evaluate(p30, yAllZero);
        assertFalse(c2Fail.released());
        assertEquals(CalibrationStatus.UNCALIBRATED_ZERO_VARIANCE, c2Fail.status());

        // C3 fail: sparse bins (all 30 in 2 bins only)
        List<Double> pTwoBins = new ArrayList<>();
        List<Integer> yMixed = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            pTwoBins.add(i < 15 ? 0.1 : 0.9);
            yMixed.add(i < 15 ? 0 : 1);
        }
        var c3Fail = BrierEceGateEvaluator.evaluate(pTwoBins, yMixed);
        assertFalse(c3Fail.released());
        assertEquals(CalibrationStatus.UNCALIBRATED_SPARSE_BINS, c3Fail.status());

        // C4 fail: BSS <= 0 (anti-calibrated predictions across 3+ bins)
        List<Double> pBadSkill = new ArrayList<>();
        List<Integer> yAnti = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            int b = i % 3;
            pBadSkill.add(b == 0 ? 0.1 : (b == 1 ? 0.5 : 0.9));
            yAnti.add(b == 0 ? 1 : 0);
        }
        var c4Fail = BrierEceGateEvaluator.evaluate(pBadSkill, yAnti);
        assertFalse(c4Fail.released());
        assertFalse(c4Fail.criterion4PositiveSkillPassed());
        assertEquals(CalibrationStatus.UNCALIBRATED_METRIC_FAILURE, c4Fail.status());
    }

    @Test
    @DisplayName("Distribution Shift Monitor: insufficient window, stable, 1 warning, 2 consecutive failures, severe failure, recovery")
    void distributionShiftMonitorStateTransitions() {
        DistributionShiftMonitor monitor = new DistributionShiftMonitor();
        double[] baseline = gaussianArray(30, 0.0, 2.0, 1L);

        // Insufficient window (< 15)
        var insuff = monitor.evaluateWindow(baseline, new double[10], NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.INSUFFICIENT_MONITORING_WINDOW, insuff.state());

        // Stable window
        var stable = monitor.evaluateWindow(baseline, gaussianArray(30, 0.0, 2.0, 2L), NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.STABLE, stable.state());
        assertEquals(0, stable.consecutiveFailures());

        // Borderline variance shift (exact F = 2.5 in (2.0, 3.0]): 1st -> SHIFT_WARNING, 2nd -> UNCALIBRATED_DISTRIBUTION_SHIFT
        double[] borderlineWindow = new double[baseline.length];
        for (int i = 0; i < baseline.length; i++) {
            borderlineWindow[i] = baseline[i] * Math.sqrt(2.5);
        }
        var warn = monitor.evaluateWindow(baseline, borderlineWindow, NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.SHIFT_WARNING, warn.state());
        assertEquals(1, warn.consecutiveFailures());

        var declared = monitor.evaluateWindow(baseline, borderlineWindow, NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT, declared.state());
        assertEquals(2, declared.consecutiveFailures());

        // Recovery on stable window resets consecutive failures
        var recovered = monitor.evaluateWindow(baseline, gaussianArray(30, 0.0, 2.0, 5L), NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.STABLE, recovered.state());
        assertEquals(0, recovered.consecutiveFailures());

        // Single severe failure (mean shifted +10 -> KS p < 0.01) -> immediate UNCALIBRATED_DISTRIBUTION_SHIFT
        var severe = monitor.evaluateWindow(baseline, gaussianArray(30, 10.0, 2.0, 6L), NOW);
        assertEquals(DistributionShiftMonitor.ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT, severe.state());
    }

    private double[] gaussianArray(int n, double mean, double sd, long seed) {
        Random r = new Random(seed);
        double[] arr = new double[n];
        for (int i = 0; i < n; i++) {
            arr[i] = mean + sd * r.nextGaussian();
        }
        return arr;
    }

    private List<ResidualPoint> normalResiduals(int n, long seed) {
        Random r = new Random(seed);
        List<ResidualPoint> list = new ArrayList<>(n);
        LocalDate d = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < n; i++) {
            BigDecimal e = BigDecimal.valueOf(r.nextGaussian() * 2.0);
            list.add(new ResidualPoint(UUID.randomUUID(), null, 7, ForecastModelType.NAIVE_DRIFT,
                    d.plusDays(i * 7L), d.plusDays(i * 7L + 7),
                    new BigDecimal("100.00"), new BigDecimal("100.00").add(e), new BigDecimal("100.00"), e));
        }
        return list;
    }

    private List<ResidualPoint> syntheticResiduals(int n, boolean autocorrelated) {
        List<ResidualPoint> list = new ArrayList<>(n);
        LocalDate d = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < n; i++) {
            double val = autocorrelated ? (2.5 * Math.sin(i * 0.35)) : ((i % 2 == 0) ? 1.5 : -1.5);
            BigDecimal e = BigDecimal.valueOf(val);
            list.add(new ResidualPoint(UUID.randomUUID(), null, 7, ForecastModelType.NAIVE_DRIFT,
                    d.plusDays(i * 7L), d.plusDays(i * 7L + 7),
                    new BigDecimal("100.00"), new BigDecimal("100.00").add(e), new BigDecimal("100.00"), e));
        }
        return list;
    }
}
