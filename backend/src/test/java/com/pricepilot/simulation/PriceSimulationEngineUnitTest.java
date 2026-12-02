package com.pricepilot.simulation;

import com.pricepilot.forecast.evaluation.*;
import com.pricepilot.priceobservation.PriceObservationEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic synthetic-fixture unit tests for {@link PriceSimulationEngine} (WU-07 / ADR-08).
 * Synthetic fixtures verify mathematical invariants only and do not represent production calibration evidence.
 */
class PriceSimulationEngineUnitTest {

    private static final UUID PROD_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SELLER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final PriceSimulationEngine engine = new PriceSimulationEngine();

    @Test
    @DisplayName("Tier 1 + Claim B pass: exact ECDF inequality e < P_current - Y_hat, bounded [0,1], hand-calculated expectedSavings & upwardExposure")
    void tier1EcdfExpectedSavingsAndUpwardExposure() {
        // Synthetic fixture: currentPrice = 100.00, pointForecast = 98.00 -> threshold = 2.00
        // 30 calibration residuals:
        //   15 with e = -8.00 -> simulatedPrice = 90.00 -> saving = 10.00
        //    5 with e =  2.00 -> simulatedPrice = 100.00 -> saving = 0.00 (strict inequality e < 2.00 excludes e = 2.00!)
        //   10 with e = 12.00 -> simulatedPrice = 110.00 -> saving = 0.00
        // Expected dropProbability = 15 / 30 = 0.5000
        // Expected savings = (15 * 10.00) / 30 = 5.00
        // forecast95Upper = 112.00 -> potentialUpwardExposure = 112.00 - 100.00 = 12.00
        List<ResidualPoint> calib = new ArrayList<>();
        for (int i = 0; i < 15; i++) calib.add(rp(7, "-8.00"));
        for (int i = 0; i < 5; i++) calib.add(rp(7, "2.00"));
        for (int i = 0; i < 10; i++) calib.add(rp(7, "12.00"));

        // Evaluation residuals deliberately different (e = -50.00) to prove evaluation residuals are NEVER used for ECDF
        List<ResidualPoint> eval = new ArrayList<>();
        for (int i = 0; i < 30; i++) eval.add(rp(7, "-50.00"));

        CalibrationResult cal = tier1Calibrated(30, 30, "85.00", "112.00", CalibrationStatus.CALIBRATED, true);
        HorizonEvaluationResult hResult = new HorizonEvaluationResult(
                UUID.randomUUID(), PROD_ID, SELLER_ID, 7, 120, false, false,
                null, null, null, ForecastModelType.HOLT,
                new BigDecimal("100.00"), new BigDecimal("98.00"),
                calib, eval, cal, NOW
        );

        SimulationResult sim = engine.simulate(hResult);
        assertEquals(CalibrationTier.TIER_1, sim.calibrationTier());
        assertEquals(CalibrationStatus.CALIBRATED, sim.probabilityCalibrationStatus());
        assertEquals(0, new BigDecimal("0.5000").compareTo(sim.dropProbability()));
        assertTrue(sim.dropProbability().compareTo(BigDecimal.ZERO) >= 0 && sim.dropProbability().compareTo(BigDecimal.ONE) <= 0);
        assertEquals(0, new BigDecimal("5.00").compareTo(sim.expectedSavings()));
        assertEquals(ExpectedSavingsStatus.VALIDATED_EMPIRICAL, sim.expectedSavingsStatus());
        assertEquals(0, new BigDecimal("12.00").compareTo(sim.potentialUpwardExposure()));
        assertEquals(CalibrationStatus.CALIBRATED, sim.upwardExposureStatus());
    }

    @Test
    @DisplayName("Expected savings respects zero price floor and never goes negative when forecast exceeds currentPrice")
    void expectedSavingsPriceFloorAndZeroSavings() {
        // currentPrice = 20.00, pointForecast = 10.00
        // 30 residuals with e = -15.00 -> Y_hat + e = -5.00 -> floored at 0.00 -> saving = 20.00 (not 25.00!)
        List<ResidualPoint> flooredCalib = new ArrayList<>();
        for (int i = 0; i < 30; i++) flooredCalib.add(rp(7, "-15.00"));

        CalibrationResult cal = tier1Calibrated(30, 30, "0.00", "15.00", CalibrationStatus.CALIBRATED, true);
        SimulationResult flooredSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("20.00"), new BigDecimal("10.00"), cal, flooredCalib, NOW);
        assertEquals(0, new BigDecimal("1.0000").compareTo(flooredSim.dropProbability()));
        assertEquals(0, new BigDecimal("20.00").compareTo(flooredSim.expectedSavings()));
        assertEquals(0, new BigDecimal("0.00").compareTo(flooredSim.potentialUpwardExposure())); // max(0, 15 - 20) = 0

        // All residuals yield Y_hat + e >= currentPrice -> dropProbability = 0.0000, expectedSavings = 0.00
        List<ResidualPoint> noDropCalib = new ArrayList<>();
        for (int i = 0; i < 30; i++) noDropCalib.add(rp(7, "15.00"));
        SimulationResult noDropSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("20.00"), new BigDecimal("10.00"), cal, noDropCalib, NOW);
        assertEquals(0, new BigDecimal("0.0000").compareTo(noDropSim.dropProbability()));
        assertEquals(0, new BigDecimal("0.00").compareTo(noDropSim.expectedSavings()));
    }

    @Test
    @DisplayName("Tier 2 and Tier 3 strictly suppress dropProbability and expectedSavings without parametric fallback")
    void tier2AndTier3Suppression() {
        List<ResidualPoint> calib20 = new ArrayList<>();
        for (int i = 0; i < 20; i++) calib20.add(rp(7, "-5.00"));

        CalibrationResult tier2 = new CalibrationResult(
                CalibrationTier.TIER_2,
                CalibrationStatus.PROVISIONAL_PARAMETRIC,
                CalibrationStatus.PROVISIONAL_PARAMETRIC,
                CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE,
                20, 20,
                new PredictionInterval(0.80, new BigDecimal("85.00"), new BigDecimal("105.00")),
                new PredictionInterval(0.95, new BigDecimal("80.00"), new BigDecimal("110.00")),
                0.80, 0.95, null, null, null, null, null
        );
        SimulationResult t2Sim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), tier2, calib20, NOW);
        assertNull(t2Sim.dropProbability());
        assertNull(t2Sim.expectedSavings());
        assertEquals(CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE, t2Sim.probabilityCalibrationStatus());
        assertEquals(0, new BigDecimal("10.00").compareTo(t2Sim.potentialUpwardExposure()));
        assertEquals(CalibrationStatus.PROVISIONAL_PARAMETRIC, t2Sim.upwardExposureStatus());

        CalibrationResult tier3 = new CalibrationResult(
                CalibrationTier.TIER_3,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                5, 5, null, null, null, null, null, null, null, null, null
        );
        SimulationResult t3Sim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), tier3, calib20.subList(0, 5), NOW);
        assertNull(t3Sim.dropProbability());
        assertNull(t3Sim.expectedSavings());
        assertNull(t3Sim.potentialUpwardExposure());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, t3Sim.probabilityCalibrationStatus());
    }

    @Test
    @DisplayName("Claim B failure, distribution shift, uncalibrated 95% upper bound, and horizon mismatch suppress outputs")
    void claimBFailureShiftUncalibratedIntervalAndHorizonIsolation() {
        List<ResidualPoint> calib30 = new ArrayList<>();
        for (int i = 0; i < 30; i++) calib30.add(rp(7, "-5.00"));

        // Claim B failed (e.g. ECE > 0.10) WITH CALIBRATED 95% interval:
        // dropProbability MUST be null, while expectedSavings and upwardExposure are validly computed!
        CalibrationResult failedGateWithCalibInterval = tier1Calibrated(30, 30, "80.00", "115.00", CalibrationStatus.CALIBRATED, false);
        SimulationResult decoupledSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), failedGateWithCalibInterval, calib30, NOW);
        assertNull(decoupledSim.dropProbability());
        assertEquals(CalibrationStatus.UNCALIBRATED_METRIC_FAILURE, decoupledSim.probabilityCalibrationStatus());
        assertEquals(0, new BigDecimal("10.00").compareTo(decoupledSim.expectedSavings()));
        assertEquals(ExpectedSavingsStatus.EMPIRICAL_UNVALIDATED_PROBABILITY, decoupledSim.expectedSavingsStatus());
        assertEquals(0, new BigDecimal("15.00").compareTo(decoupledSim.potentialUpwardExposure()));
        assertEquals(CalibrationStatus.CALIBRATED, decoupledSim.upwardExposureStatus());

        // Claim B failed AND interval95 uncalibrated (Claim A failure) -> all three suppressed
        CalibrationResult failedGate = tier1Calibrated(30, 30, "80.00", "115.00", CalibrationStatus.UNCALIBRATED, false);
        SimulationResult failedSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), failedGate, calib30, NOW);
        assertNull(failedSim.dropProbability());
        assertNull(failedSim.expectedSavings());
        assertEquals(ExpectedSavingsStatus.SUPPRESSED, failedSim.expectedSavingsStatus());
        assertNull(failedSim.potentialUpwardExposure());
        assertEquals(CalibrationStatus.UNCALIBRATED_METRIC_FAILURE, failedSim.probabilityCalibrationStatus());
        assertEquals(CalibrationStatus.UNCALIBRATED, failedSim.upwardExposureStatus());

        // Distribution shift -> suppresses dropProbability, expectedSavings, and potentialUpwardExposure
        var shiftResult = new DistributionShiftMonitor.ShiftCheckResult(
                DistributionShiftMonitor.ShiftState.UNCALIBRATED_DISTRIBUTION_SHIFT,
                1, 0.55, 0.20, 0.001, "Shift detected", NOW);
        CalibrationResult shiftedCal = new CalibrationResult(
                CalibrationTier.TIER_1, CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT, CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                30, 30, null, null, null, null, null, null, null, null, shiftResult);
        SimulationResult shiftedSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), shiftedCal, calib30, NOW);
        assertNull(shiftedSim.dropProbability());
        assertNull(shiftedSim.expectedSavings());
        assertEquals(ExpectedSavingsStatus.SUPPRESSED, shiftedSim.expectedSavingsStatus());
        assertNull(shiftedSim.potentialUpwardExposure());
        assertEquals(CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT, shiftedSim.probabilityCalibrationStatus());

        // Missing interval95 -> potentialUpwardExposure = null, INSUFFICIENT_CALIBRATION_DATA
        CalibrationResult missingInterval = new CalibrationResult(
                CalibrationTier.TIER_1, CalibrationStatus.UNCALIBRATED, CalibrationStatus.CALIBRATED,
                CalibrationStatus.UNCALIBRATED_METRIC_FAILURE, 30, 30, null, null, 0.80, 0.95,
                null, failedGateWithCalibInterval.claimBGateResult(), null, null, null);
        SimulationResult missingIntervalSim = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), missingInterval, calib30, NOW);
        assertNull(missingIntervalSim.potentialUpwardExposure());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, missingIntervalSim.upwardExposureStatus());

        // Horizon isolation: 14-day residuals passed to 7-day simulation -> excluded -> suppressed
        List<ResidualPoint> wrongHorizonCalib = new ArrayList<>();
        for (int i = 0; i < 30; i++) wrongHorizonCalib.add(rp(14, "-5.00"));
        CalibrationResult okCal = tier1Calibrated(30, 30, "80.00", "110.00", CalibrationStatus.CALIBRATED, true);
        SimulationResult horizonMismatch = engine.simulate(
                PROD_ID, SELLER_ID, 7, new BigDecimal("100.00"), new BigDecimal("95.00"), okCal, wrongHorizonCalib, NOW);
        assertNull(horizonMismatch.dropProbability());
        assertNull(horizonMismatch.expectedSavings());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, horizonMismatch.probabilityCalibrationStatus());

        // Null evaluation abstains cleanly
        SimulationResult nullSim = engine.simulate(null);
        assertNull(nullSim.dropProbability());
        assertNull(nullSim.expectedSavings());
        assertNull(nullSim.potentialUpwardExposure());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, nullSim.probabilityCalibrationStatus());
    }

    @Test
    @DisplayName("countEligibleDistinctUtcDates counts distinct eligible UTC dates for N = 0, 1, 2, 3, 4, 5")
    void distinctUtcDateCountBoundaries() {
        for (int n = 0; n <= 5; n++) {
            List<PriceObservationEntity> obs = new ArrayList<>();
            for (int d = 0; d < n; d++) {
                Instant day = NOW.minusSeconds((long) (n - d) * 86400L);
                obs.add(PriceObservationEntity.builder()
                        .id(UUID.randomUUID())
                        .observedAt(day)
                        .provenanceType("LIVE")
                        .verificationStatus("VERIFIED")
                        .build());
                // Same UTC date second observation must NOT inflate N
                obs.add(PriceObservationEntity.builder()
                        .id(UUID.randomUUID())
                        .observedAt(day.plusSeconds(3600))
                        .provenanceType("LIVE")
                        .verificationStatus("VERIFIED")
                        .build());
            }
            // Add SIMULATED and UNVERIFIED on another date (must NOT inflate N)
            obs.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .observedAt(NOW.minusSeconds(10 * 86400L))
                    .provenanceType("SIMULATED")
                    .verificationStatus("UNVERIFIED")
                    .build());
            assertEquals(n, PriceSimulationEngine.countEligibleDistinctUtcDates(obs));
        }
    }

    private ResidualPoint rp(int horizonDays, String residual) {
        return new ResidualPoint(
                PROD_ID, SELLER_ID, horizonDays, ForecastModelType.HOLT,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 1).plusDays(horizonDays),
                new BigDecimal("100.00"), new BigDecimal("95.00"), new BigDecimal("100.00"),
                new BigDecimal(residual)
        );
    }

    private CalibrationResult tier1Calibrated(
            int mCalib, int mEval, String lower95, String upper95,
            CalibrationStatus intervalStatus, boolean gateReleased) {
        CalibrationStatus probStatus = gateReleased
                ? CalibrationStatus.CALIBRATED
                : CalibrationStatus.UNCALIBRATED_METRIC_FAILURE;
        BrierEceGateEvaluator.GateEvaluationResult gate = new BrierEceGateEvaluator.GateEvaluationResult(
                probStatus, gateReleased, mEval, 0.5, 0.15, 0.25, 0.40, 0.05,
                new int[]{10, 0, 10, 0, 10}, true, true, true, gateReleased, gateReleased,
                gateReleased ? null : "BSS <= 0"
        );
        return new CalibrationResult(
                CalibrationTier.TIER_1,
                gateReleased && intervalStatus == CalibrationStatus.CALIBRATED ? CalibrationStatus.CALIBRATED : probStatus,
                intervalStatus,
                probStatus,
                mCalib, mEval,
                new PredictionInterval(0.80, new BigDecimal(lower95), new BigDecimal(upper95)),
                new PredictionInterval(0.95, new BigDecimal(lower95), new BigDecimal(upper95)),
                0.80, 0.95, null, gate, null, null, null
        );
    }
}
