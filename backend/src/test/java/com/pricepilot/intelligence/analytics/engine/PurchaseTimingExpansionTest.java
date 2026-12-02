package com.pricepilot.intelligence.analytics.engine;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.intelligence.analytics.model.*;
import com.pricepilot.seasonality.MarketRegion;
import com.pricepilot.seasonality.SeasonalityImpactResult;
import com.pricepilot.seasonality.SeasonalityImpactStatus;
import com.pricepilot.simulation.ExpectedSavingsStatus;
import com.pricepilot.simulation.SimulationResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for WU-07 Purchase Timing Expansion in {@link PurchaseSignalGenerator}
 * and backward compatibility of {@link ProductAnalyticsResponseDTO}.
 */
class PurchaseTimingExpansionTest {

    private final PurchaseSignalGenerator generator = new PurchaseSignalGenerator();

    @Test
    @DisplayName("Legacy signals BUY_NOW, GOOD_TIME, WAIT, NEUTRAL, INSUFFICIENT_DATA remain preserved")
    void legacySignalsPreserved() {
        PriceStatistics lowStats = stats("80.00", "80.00", "100.00", "120.00", 10);
        assertEquals(PurchaseSignal.BUY_NOW, generator.generateSignal(
                lowStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.EXCELLENT_DEAL, 10.0).signal());

        assertEquals(PurchaseSignal.GOOD_TIME, generator.generateSignal(
                lowStats, PriceTrend.FALLING, -3.0, PriceVolatility.LOW, 0.02, DealQuality.EXCELLENT_DEAL, 15.0).signal());

        PriceStatistics highStats = stats("120.00", "80.00", "100.00", "120.00", 10);
        assertEquals(PurchaseSignal.WAIT, generator.generateSignal(
                highStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.HIGH_PRICE, 90.0).signal());

        PriceStatistics midStats = stats("100.00", "80.00", "100.00", "120.00", 10);
        assertEquals(PurchaseSignal.NEUTRAL, generator.generateSignal(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0).signal());

        PriceStatistics insufficientStats = stats("100.00", "100.00", "100.00", "100.00", 1);
        assertEquals(PurchaseSignal.INSUFFICIENT_DATA, generator.generateSignal(
                insufficientStats, PriceTrend.INSUFFICIENT_DATA, null, PriceVolatility.INSUFFICIENT_DATA, null, DealQuality.INSUFFICIENT_DATA, null).signal());
    }

    @Test
    @DisplayName("MONITOR and CONSIDER_ALTERNATIVE reachable; probability abstention never invents probability")
    void monitorConsiderAlternativeAndAbstention() {
        PriceStatistics midStats = stats("100.00", "80.00", "100.00", "120.00", 10);
        PriceStatistics highStats = stats("120.00", "80.00", "100.00", "120.00", 10);

        // MONITOR via calibrated moderate drop probability (0.45)
        SimulationResult moderateSim = new SimulationResult(
                UUID.randomUUID(), null, 7, new BigDecimal("100.00"), new BigDecimal("96.00"), new BigDecimal("108.00"),
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, CalibrationStatus.CALIBRATED, CalibrationStatus.CALIBRATED,
                30, 30, new BigDecimal("0.4500"), new BigDecimal("4.00"), ExpectedSavingsStatus.VALIDATED_EMPIRICAL,
                new BigDecimal("8.00"), CalibrationStatus.CALIBRATED,
                "Calibrated", Instant.now());

        var monitorDecision = generator.generateTimingDecision(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                moderateSim, null, null);
        assertEquals(PurchaseSignal.MONITOR, monitorDecision.signal());
        assertTrue(monitorDecision.probabilityCalibrated());
        assertEquals(0, new BigDecimal("0.4500").compareTo(monitorDecision.dropProbability()));

        // CONSIDER_ALTERNATIVE via HIGH_PRICE + rising trend
        var considerAlt = generator.generateTimingDecision(
                highStats, PriceTrend.RISING, 6.0, PriceVolatility.MEDIUM, 0.08, DealQuality.HIGH_PRICE, 92.0,
                null, null, null);
        assertEquals(PurchaseSignal.CONSIDER_ALTERNATIVE, considerAlt.signal());
        assertFalse(considerAlt.probabilityCalibrated());
        assertNull(considerAlt.dropProbability());
        assertNull(considerAlt.expectedSavings());
        assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, considerAlt.probabilityCalibrationStatus());
    }

    @Test
    @DisplayName("Missing/unverified inventory does not trigger low-stock penalty; verified inventory applies only when present")
    void verifiedInventoryHandling() {
        PriceStatistics goodStats = stats("90.00", "80.00", "100.00", "120.00", 10);

        // Missing inventory -> GOOD_TIME (no artificial low-stock BUY_NOW promotion)
        var missingInv = generator.generateTimingDecision(
                goodStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.GOOD_DEAL, 30.0,
                null, null, null);
        assertEquals(PurchaseSignal.GOOD_TIME, missingInv.signal());
        assertFalse(missingInv.verifiedInventoryUsed());

        // Unverified inventory with count=1 -> still ignored
        var unverifiedInv = generator.generateTimingDecision(
                goodStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.GOOD_DEAL, 30.0,
                null, new PurchaseSignalGenerator.InventoryEvidence(false, true, 1), null);
        assertEquals(PurchaseSignal.GOOD_TIME, unverifiedInv.signal());
        assertFalse(unverifiedInv.verifiedInventoryUsed());

        // Verified real-time low stock (count=2) -> promotes GOOD_DEAL to BUY_NOW
        var verifiedLow = generator.generateTimingDecision(
                goodStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.GOOD_DEAL, 30.0,
                null, new PurchaseSignalGenerator.InventoryEvidence(true, true, 2), null);
        assertEquals(PurchaseSignal.BUY_NOW, verifiedLow.signal());
        assertTrue(verifiedLow.verifiedInventoryUsed());

        // Verified real-time out-of-stock -> CONSIDER_ALTERNATIVE
        var verifiedOos = generator.generateTimingDecision(
                goodStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.GOOD_DEAL, 30.0,
                null, new PurchaseSignalGenerator.InventoryEvidence(true, false, 0), null);
        assertEquals(PurchaseSignal.CONSIDER_ALTERNATIVE, verifiedOos.signal());
        assertTrue(verifiedOos.verifiedInventoryUsed());
    }

    @Test
    @DisplayName("Optional WU-06 seasonality modifies decision only when ESTIMATED_DISCOUNT; insufficient seasonality leaves base decision intact")
    void optionalSeasonalityModifier() {
        PriceStatistics midStats = stats("100.00", "80.00", "100.00", "120.00", 10);

        SeasonalityImpactResult insufficient = new SeasonalityImpactResult(
                "Laptop", MarketRegion.US, 1, null, new BigDecimal("0.00"), null, null,
                SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES, "M < 3");
        var baseDecision = generator.generateTimingDecision(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                null, null, insufficient);
        assertEquals(PurchaseSignal.NEUTRAL, baseDecision.signal());
        assertNull(baseDecision.appliedSeasonalDiscountPercent());
        assertEquals("INSUFFICIENT_OCCURRENCES", baseDecision.seasonalModifierStatus());

        SeasonalityImpactResult validDiscount = new SeasonalityImpactResult(
                "Laptop", MarketRegion.US, 6, new BigDecimal("15.00"), new BigDecimal("15.00"), 0.03125, 0.03125,
                SeasonalityImpactStatus.ESTIMATED_DISCOUNT, "Significant");
        var seasonalDecision = generator.generateTimingDecision(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                null, null, validDiscount);
        assertEquals(PurchaseSignal.MONITOR, seasonalDecision.signal());
        assertEquals(0, new BigDecimal("15.00").compareTo(seasonalDecision.appliedSeasonalDiscountPercent()));
        assertEquals("ESTIMATED_DISCOUNT", seasonalDecision.seasonalModifierStatus());
    }

    @Test
    @DisplayName("AdvancedPriceAnalyticsEngine and ProductAnalyticsResponseDTO expose timingDecision alongside purchaseSignal")
    void engineAndDtoExposeTimingDecision() {
        AdvancedPriceAnalyticsEngine engine = new AdvancedPriceAnalyticsEngine(
                new HistoricalDataNormalizer(),
                new StatisticalPriceAnalyzer(),
                new PriceTrendAnalyzer(),
                new PricePositionAnalyzer(),
                generator,
                new PriceEventDetector()
        );
        var res = engine.analyze(new BigDecimal("100.00"), List.of());
        assertEquals(PurchaseSignal.INSUFFICIENT_DATA, res.signal().signal());
        assertNotNull(res.timingDecision());
        assertEquals(PurchaseSignal.INSUFFICIENT_DATA, res.timingDecision().signal());

        ProductAnalyticsResponseDTO dto = ProductAnalyticsResponseDTO.builder()
                .productId(UUID.randomUUID())
                .purchaseSignal(res.signal().signal())
                .timingDecision(res.timingDecision())
                .build();
        assertEquals(PurchaseSignal.INSUFFICIENT_DATA, dto.getPurchaseSignal());
        assertNotNull(dto.getTimingDecision());
    }

    @Test
    @DisplayName("WU-04 forecast eligibility boundaries N = 0..5 suppress forecast recommendations when N < 3")
    void forecastEligibilityBoundaries() {
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, PurchaseSignalGenerator.classifyForecastEligibility(0));
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, PurchaseSignalGenerator.classifyForecastEligibility(1));
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, PurchaseSignalGenerator.classifyForecastEligibility(2));
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.PROVISIONAL_POINT_ONLY, PurchaseSignalGenerator.classifyForecastEligibility(3));
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.PROVISIONAL_POINT_ONLY, PurchaseSignalGenerator.classifyForecastEligibility(4));
        assertEquals(PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, PurchaseSignalGenerator.classifyForecastEligibility(5));

        PriceStatistics midStats = stats("100.00", "80.00", "100.00", "120.00", 10);
        SimulationResult sim = new SimulationResult(
                UUID.randomUUID(), null, 7, new BigDecimal("100.00"), new BigDecimal("90.00"), new BigDecimal("105.00"),
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, CalibrationStatus.CALIBRATED, CalibrationStatus.CALIBRATED,
                30, 30, new BigDecimal("0.7500"), new BigDecimal("10.00"), ExpectedSavingsStatus.VALIDATED_EMPIRICAL,
                new BigDecimal("5.00"), CalibrationStatus.CALIBRATED, "Calibrated", Instant.now());

        // With N=2 (< 3), forecast/simulation evidence MUST NOT drive WAIT
        var n2Decision = generator.generateTimingDecision(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, 2, sim, null, null);
        assertEquals(PurchaseSignal.NEUTRAL, n2Decision.signal());
        assertFalse(n2Decision.probabilityCalibrated());
        assertNull(n2Decision.dropProbability());

        // With N=5 (>= 5), calibrated simulation drives WAIT
        var n5Decision = generator.generateTimingDecision(
                midStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, 5, sim, null, null);
        assertEquals(PurchaseSignal.WAIT, n5Decision.signal());
        assertTrue(n5Decision.probabilityCalibrated());
    }

    @Test
    @DisplayName("Rule precedence: rising trend alone or upward exposure alone does not trigger CONSIDER_ALTERNATIVE; MONITOR reachable without calibrated probability")
    void decisionRulePrecedenceAndUncalibratedMonitor() {
        PriceStatistics fairStats = stats("100.00", "80.00", "100.00", "120.00", 10);

        // Rising trend alone on FAIR_PRICE -> NEUTRAL (NOT CONSIDER_ALTERNATIVE)
        var risingOnly = generator.generateTimingDecision(
                fairStats, PriceTrend.RISING, 6.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                null, null, null);
        assertEquals(PurchaseSignal.NEUTRAL, risingOnly.signal());

        // Upward exposure >= 10% alone on FAIR_PRICE -> NEUTRAL (NOT CONSIDER_ALTERNATIVE)
        SimulationResult highExposureSim = new SimulationResult(
                UUID.randomUUID(), null, 7, new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("115.00"),
                CalibrationTier.TIER_2, CalibrationStatus.PROVISIONAL_PARAMETRIC, CalibrationStatus.PROVISIONAL_PARAMETRIC,
                CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE, 20, 20, null, null, ExpectedSavingsStatus.SUPPRESSED,
                new BigDecimal("15.00"), CalibrationStatus.PROVISIONAL_PARAMETRIC, "Provisional", Instant.now());
        var exposureOnly = generator.generateTimingDecision(
                fairStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.FAIR_PRICE, 50.0,
                PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, 20, highExposureSim, null, null);
        assertEquals(PurchaseSignal.NEUTRAL, exposureOnly.signal());
        assertFalse(exposureOnly.probabilityCalibrated());
        assertNull(exposureOnly.dropProbability());

        // HIGH_PRICE + high upward exposure -> CONSIDER_ALTERNATIVE
        PriceStatistics highStats = stats("100.00", "70.00", "85.00", "100.00", 10);
        var highPriceWithExposure = generator.generateTimingDecision(
                highStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.HIGH_PRICE, 95.0,
                PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, 20, highExposureSim, null, null);
        assertEquals(PurchaseSignal.CONSIDER_ALTERNATIVE, highPriceWithExposure.signal());

        // Legacy WAIT on HIGH_PRICE without simulation is distinguishable from calibrated WAIT
        var legacyWait = generator.generateTimingDecision(
                highStats, PriceTrend.STABLE, 0.0, PriceVolatility.LOW, 0.02, DealQuality.HIGH_PRICE, 95.0,
                null, null, null);
        assertEquals(PurchaseSignal.WAIT, legacyWait.signal());
        assertFalse(legacyWait.probabilityCalibrated());
        assertNull(legacyWait.dropProbability());

        // GOOD_DEAL / EXCELLENT_DEAL with HIGH volatility -> GOOD_TIME / BUY_NOW (precedes MONITOR)
        PriceStatistics goodStats = stats("90.00", "80.00", "100.00", "120.00", 10);
        var goodHighVol = generator.generateTimingDecision(
                goodStats, PriceTrend.STABLE, 0.0, PriceVolatility.HIGH, 0.20, DealQuality.GOOD_DEAL, 30.0,
                null, null, null);
        assertEquals(PurchaseSignal.GOOD_TIME, goodHighVol.signal());

        // MONITOR reachable without calibrated probability (HIGH volatility on FAIR_PRICE)
        var uncalibratedMonitor = generator.generateTimingDecision(
                fairStats, PriceTrend.STABLE, 0.0, PriceVolatility.HIGH, 0.20, DealQuality.FAIR_PRICE, 50.0,
                null, null, null);
        assertEquals(PurchaseSignal.MONITOR, uncalibratedMonitor.signal());
        assertFalse(uncalibratedMonitor.probabilityCalibrated());
        assertNull(uncalibratedMonitor.dropProbability());
    }

    private PriceStatistics stats(String current, String min, String avg, String max, int count) {
        return PriceStatistics.builder()
                .currentPrice(new BigDecimal(current))
                .historicalMin(new BigDecimal(min))
                .historicalAvg(new BigDecimal(avg))
                .historicalMax(new BigDecimal(max))
                .historicalMedian(new BigDecimal(avg))
                .priceRange(new BigDecimal(max).subtract(new BigDecimal(min)))
                .observationCount(count)
                .build();
    }
}
