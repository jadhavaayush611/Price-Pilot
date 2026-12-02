package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.forecast.evaluation.*;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.simulation.ExpectedSavingsStatus;
import com.pricepilot.simulation.SimulationResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PredictiveAlertRuleEvaluatorUnitTest {

    private static final UUID PROD_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");

    private final PredictiveAlertRuleEvaluator evaluator = new PredictiveAlertRuleEvaluator();

    @Test
    @DisplayName("Target crossing: triggers when currentPrice > targetPrice and predictedPrice <= targetPrice (inclusive)")
    void targetCrossingAndEqualityBoundary() {
        HorizonEvaluationResult eval = evalResult("100.00", "90.00");
        TimingDecisionPair pair = decisionPair(
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                false, null, null);

        // Strictly below target
        var hit = evaluator.evaluateTargetCrossing(new BigDecimal("92.00"), eval, pair.sim, pair.decision, null);
        assertNotNull(hit);
        assertEquals(0, new BigDecimal("90.00").compareTo(hit.predictedPrice()));
        assertEquals(PurchaseSignal.WAIT, hit.timingSignal());
        assertNull(hit.dropProbability()); // Suppressed probability preserved as null

        // Equality boundary: predictedPrice == targetPrice (90.00 == 90.00) -> triggers
        var eqTarget = evaluator.evaluateTargetCrossing(new BigDecimal("90.00"), eval, pair.sim, pair.decision, null);
        assertNotNull(eqTarget);

        // No crossing: predictedPrice > targetPrice (90.00 > 89.00) -> null
        assertNull(evaluator.evaluateTargetCrossing(new BigDecimal("89.00"), eval, pair.sim, pair.decision, null));

        // Equality boundary on currentPrice: currentPrice == targetPrice (100.00 == 100.00) -> already at target, no predictive crossing
        assertNull(evaluator.evaluateTargetCrossing(new BigDecimal("100.00"), eval, pair.sim, pair.decision, null));
    }

    @Test
    @DisplayName("Abstention on N < 3, missing prices, and uncalibrated probability threshold")
    void abstentionAndProbabilityThreshold() {
        HorizonEvaluationResult eval = evalResult("100.00", "85.00");

        // N < 3 -> INSUFFICIENT_DATA -> abstains
        TimingDecisionPair n2Pair = decisionPair(
                PurchaseSignal.NEUTRAL, PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA,
                false, null, null);
        assertNull(evaluator.evaluateTargetCrossing(new BigDecimal("90.00"), eval, n2Pair.sim, n2Pair.decision, null));

        // Missing predictedPrice -> abstains
        HorizonEvaluationResult missingPred = evalResult("100.00", null);
        TimingDecisionPair okPair = decisionPair(
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                false, null, null);
        assertNull(evaluator.evaluateTargetCrossing(new BigDecimal("90.00"), missingPred, okPair.sim, okPair.decision, null));

        // Missing currentPrice -> abstains
        HorizonEvaluationResult missingCur = evalResult(null, "85.00");
        assertNull(evaluator.evaluateTargetCrossing(new BigDecimal("90.00"), missingCur, okPair.sim, okPair.decision, null));

        // Probability-threshold alert requires probabilityCalibrated == true
        assertNull(evaluator.evaluateTargetCrossing(
                new BigDecimal("90.00"), eval, okPair.sim, okPair.decision, new BigDecimal("0.50")));

        // Calibrated probability >= threshold triggers
        TimingDecisionPair calPair = decisionPair(
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                true, new BigDecimal("0.6500"), new BigDecimal("15.00"));
        var calHit = evaluator.evaluateTargetCrossing(
                new BigDecimal("90.00"), eval, calPair.sim, calPair.decision, new BigDecimal("0.50"));
        assertNotNull(calHit);
        assertEquals(0, new BigDecimal("0.6500").compareTo(calHit.dropProbability()));
        assertEquals(0, new BigDecimal("15.00").compareTo(calHit.expectedSavings()));
    }

    @Test
    @DisplayName("Superseding: >= 3% shift or timing signal change supersedes; < 3% and same signal does not")
    void supersedingThresholdAndSignalChange() {
        BigDecimal orig = new BigDecimal("100.00");

        // Exactly 3.00% down and 3.00% up supersede
        assertTrue(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("97.00"), "WAIT"));
        assertTrue(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("103.00"), "WAIT"));

        // Just below 3%, including 2.9999995% which previously rounded up to 0.030000 at scale 6
        assertFalse(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("97.01"), "WAIT"));
        assertFalse(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("102.99"), "WAIT"));
        assertFalse(evaluator.shouldSupersede(new BigDecimal("100.0000000"), "WAIT", new BigDecimal("97.0000005"), "WAIT"));

        // Just above 3% supersedes
        assertTrue(evaluator.shouldSupersede(new BigDecimal("100.0000000"), "WAIT", new BigDecimal("96.9999995"), "WAIT"));

        // Timing signal change supersedes even with 0% price change or null/zero prices
        assertTrue(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("100.00"), "BUY_NOW"));
        assertTrue(evaluator.shouldSupersede(null, "WAIT", null, "BUY_NOW"));

        // Zero, negative, and null prices safely return false when signal unchanged
        assertFalse(evaluator.shouldSupersede(BigDecimal.ZERO, "WAIT", new BigDecimal("10.00"), "WAIT"));
        assertFalse(evaluator.shouldSupersede(new BigDecimal("-5.00"), "WAIT", new BigDecimal("10.00"), "WAIT"));
        assertFalse(evaluator.shouldSupersede(orig, "WAIT", BigDecimal.ZERO, "WAIT"));
        assertFalse(evaluator.shouldSupersede(orig, "WAIT", new BigDecimal("-1.00"), "WAIT"));
        assertFalse(evaluator.shouldSupersede(orig, "WAIT", null, "WAIT"));
        assertFalse(evaluator.shouldSupersede(null, "WAIT", new BigDecimal("90.00"), "WAIT"));
    }

    private HorizonEvaluationResult evalResult(String current, String predicted) {
        CalibrationResult cal = new CalibrationResult(
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, CalibrationStatus.CALIBRATED,
                CalibrationStatus.CALIBRATED, 30, 30, null, null, 0.80, 0.95, null, null, null, null, null);
        return new HorizonEvaluationResult(
                UUID.randomUUID(), PROD_ID, null, 7, 100, false, false,
                null, null, null, ForecastModelType.HOLT,
                current != null ? new BigDecimal(current) : null,
                predicted != null ? new BigDecimal(predicted) : null,
                List.of(), List.of(), cal, NOW);
    }

    private record TimingDecisionPair(SimulationResult sim, PurchaseSignalGenerator.TimingDecision decision) {}

    private TimingDecisionPair decisionPair(
            PurchaseSignal signal,
            PurchaseSignalGenerator.ForecastEligibility eligibility,
            boolean probCalibrated,
            BigDecimal dropProb,
            BigDecimal savings) {
        CalibrationStatus probStatus = probCalibrated ? CalibrationStatus.CALIBRATED : CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE;
        SimulationResult sim = new SimulationResult(
                PROD_ID, null, 7, new BigDecimal("100.00"), new BigDecimal("90.00"), null,
                CalibrationTier.TIER_1, probStatus, CalibrationStatus.CALIBRATED, probStatus,
                30, 30, dropProb, savings,
                probCalibrated ? ExpectedSavingsStatus.VALIDATED_EMPIRICAL : ExpectedSavingsStatus.SUPPRESSED,
                null, CalibrationStatus.CALIBRATED, "test", NOW);
        var td = new PurchaseSignalGenerator.TimingDecision(
                signal, "reason", List.of(), dropProb, savings, sim.expectedSavingsStatus(),
                null, probStatus, probCalibrated, eligibility, 30, null, "ABSENT", false);
        return new TimingDecisionPair(sim, td);
    }
}
