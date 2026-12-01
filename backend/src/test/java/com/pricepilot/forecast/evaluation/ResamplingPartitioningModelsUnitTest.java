package com.pricepilot.forecast.evaluation;

import com.pricepilot.priceobservation.PriceObservationEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResamplingPartitioningModelsUnitTest {

    private static final Instant AS_OF = Instant.parse("2026-12-01T23:59:59Z");

    @Test
    @DisplayName("Resampling: UTC midnight boundaries, same-day & same-second ties, ZOH fill, >14d gap, future & ADR-17 filtering")
    void resamplingHandlesBoundariesTiesGapsAndFiltering() {
        UUID idLow = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID idHigh = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        Instant d1Morning = Instant.parse("2026-11-01T08:00:00Z");
        Instant d1BeforeMidnight = Instant.parse("2026-11-01T23:59:59Z");
        Instant d2AfterMidnight = Instant.parse("2026-11-02T00:00:00Z");
        Instant d18 = Instant.parse("2026-11-18T12:00:00Z"); // 16-day gap from Nov 2 -> discontinuous

        List<PriceObservationEntity> inputs = List.of(
                // Same-day earlier observation (should lose to 23:59:59Z)
                obs(UUID.randomUUID(), "99.00", d1Morning, d1Morning, "LIVE", "VERIFIED"),
                // Same-second tie at d1BeforeMidnight (newer createdAt wins -> 105.00)
                obs(idLow, "101.00", d1BeforeMidnight, d1BeforeMidnight, "LIVE", "VERIFIED"),
                obs(idHigh, "105.00", d1BeforeMidnight, d1BeforeMidnight.plusSeconds(5), "LIVE", "VERIFIED"),
                // Exactly midnight on Nov 2 belongs to Nov 2
                obs(UUID.randomUUID(), "110.00", d2AfterMidnight, d2AfterMidnight, "OFFLINE_SNAPSHOT", "VERIFIED"),
                // Ineligible SIMULATED and UNVERIFIED must be excluded
                obs(UUID.randomUUID(), "999.00", d2AfterMidnight.plusSeconds(60), d2AfterMidnight, "SIMULATED", "UNVERIFIED"),
                obs(UUID.randomUUID(), "888.00", d2AfterMidnight.plusSeconds(120), d2AfterMidnight, "LIVE", "UNVERIFIED"),
                // Future observation after AS_OF must be excluded
                obs(UUID.randomUUID(), "777.00", AS_OF.plusSeconds(1), AS_OF, "LIVE", "VERIFIED"),
                // Observation on Nov 18 (creates 16-day gap from Nov 2 -> ZOH fills Nov 3..Nov 17 with 110.00)
                obs(UUID.randomUUID(), "120.00", d18, d18, "LIVE", "VERIFIED")
        );

        ResampledDailySeries resampled = UtcDailySeriesResampler.resample(inputs, AS_OF);
        assertEquals(18, resampled.points().size()); // Nov 1 .. Nov 18 inclusive
        assertEquals(3, resampled.distinctGenuineDays()); // Nov 1, Nov 2, Nov 18
        assertEquals(16L, resampled.longestGapDays());
        assertTrue(resampled.discontinuous());
        assertTrue(resampled.stale()); // Nov 18 to Dec 1 > 168h

        assertEquals(LocalDate.of(2026, 11, 1), resampled.points().get(0).utcDate());
        assertEquals(0, new BigDecimal("105.00").compareTo(resampled.points().get(0).priceUsd()));
        assertTrue(resampled.points().get(0).actualObservation());

        assertEquals(LocalDate.of(2026, 11, 2), resampled.points().get(1).utcDate());
        assertEquals(0, new BigDecimal("110.00").compareTo(resampled.points().get(1).priceUsd()));
        assertTrue(resampled.points().get(1).actualObservation());

        // Forward-filled day Nov 10 carries 110.00 with actualObservation = false
        assertEquals(LocalDate.of(2026, 11, 10), resampled.points().get(9).utcDate());
        assertEquals(0, new BigDecimal("110.00").compareTo(resampled.points().get(9).priceUsd()));
        assertFalse(resampled.points().get(9).actualObservation());

        assertEquals(LocalDate.of(2026, 11, 18), resampled.points().get(17).utcDate());
        assertEquals(0, new BigDecimal("120.00").compareTo(resampled.points().get(17).priceUsd()));
    }

    @Test
    @DisplayName("Partitioning: exact 60/20/20 split, >=30 training days check, non-overlapping horizon origins")
    void partitioningAndNonOverlappingOrigins() {
        List<PriceObservationEntity> shortSeries = dailyLinearSeries(40, 100.0, 0.5);
        ResampledDailySeries shortResampled = UtcDailySeriesResampler.resample(shortSeries, AS_OF);
        ChronologicalPartitions shortParts = ChronologicalPartitioner.partition(shortResampled);
        // 40 * 0.60 = 24 < 30 -> insufficientTrainingDays
        assertEquals(24, shortParts.train().size());
        assertEquals(8, shortParts.calibration().size());
        assertEquals(8, shortParts.evaluation().size());
        assertFalse(shortParts.sufficientTrainingDays());

        List<PriceObservationEntity> fullSeries = dailyLinearSeries(100, 100.0, 0.5);
        ResampledDailySeries fullResampled = UtcDailySeriesResampler.resample(fullSeries, AS_OF);
        ChronologicalPartitions fullParts = ChronologicalPartitioner.partition(fullResampled);
        assertEquals(60, fullParts.train().size());
        assertEquals(20, fullParts.calibration().size());
        assertEquals(20, fullParts.evaluation().size());
        assertTrue(fullParts.sufficientTrainingDays());

        // Non-overlapping origins in [60, 80) for h=7: 60 (target 67), 67 (target 74) -> 74+7=81 >= 80 stops!
        List<Integer> origins7 = ChronologicalPartitioner.selectNonOverlappingOrigins(60, 80, 7);
        assertEquals(List.of(60, 67), origins7);

        // For h=30 on [60, 80): 0 origins
        assertTrue(ChronologicalPartitioner.selectNonOverlappingOrigins(60, 80, 30).isEmpty());
    }

    @Test
    @DisplayName("Models & Leakage: Naive Drift, SES, Holt constant/linear fitting, benchmark pass/fallback, and zero future leakage")
    void modelsBenchmarkAndFutureNonInterference() {
        // Constant series -> Holt & Naive Drift tie (MAE=0) -> benchmark falls back to Naive Drift
        List<PriceObservationEntity> constantObs = dailyLinearSeries(120, 150.0, 0.0);
        HorizonEvaluationResult constResult = ForecastEvaluationHarness.evaluateHorizon(
                UUID.randomUUID(), null, 7, constantObs, AS_OF);
        assertEquals(ForecastModelType.NAIVE_DRIFT, constResult.selectedModel());
        assertEquals(0, new BigDecimal("150.00").compareTo(constResult.currentPointForecast()));

        // Linearly trending series (200 days -> D_calib=40 days -> 5 non-overlapping h=7 origins) -> Holt beats Naive Drift
        List<PriceObservationEntity> trendObs = dailyLinearSeries(200, 100.0, 1.0);
        HorizonEvaluationResult trendResult = ForecastEvaluationHarness.evaluateHorizon(
                UUID.randomUUID(), null, 7, trendObs, AS_OF);
        assertEquals(ForecastModelType.HOLT, trendResult.selectedModel());
        assertTrue(trendResult.benchmarkComparison().holtMae()
                .compareTo(trendResult.benchmarkComparison().naiveDriftMae()) < 0);

        // Future-observation non-interference at origin: adding points after origin t must not change forecast at t
        ResampledDailySeries series = UtcDailySeriesResampler.resample(trendObs, AS_OF);
        FittedForecastModel holt = PointForecastModels.fitHolt(series.points().subList(0, 90));
        BigDecimal forecastBefore = PointForecastModels.forecastAtOrigin(series.points(), 95, 7, holt);

        List<DailyPricePoint> mutatedFuture = new ArrayList<>(series.points());
        mutatedFuture.set(96, new DailyPricePoint(mutatedFuture.get(96).utcDate(), new BigDecimal("9999.00"), true, AS_OF));
        BigDecimal forecastAfter = PointForecastModels.forecastAtOrigin(mutatedFuture, 95, 7, holt);
        assertEquals(forecastBefore, forecastAfter);
    }

    @Test
    @DisplayName("Benchmark isolation: calibration/evaluation observations cannot affect selected model or benchmark MAE")
    void benchmarkSelectionUsesOnlyTrainingPartitionAndIsInvariantToCalibAndEval() {
        // 200-day linear trend: D_train = [0..120), fit=[0..60), val=[60..120) -> 8 non-overlapping h=7 origins
        List<PriceObservationEntity> baselineObs = dailyLinearSeries(200, 100.0, 1.0);
        HorizonEvaluationResult baseEval = ForecastEvaluationHarness.evaluateHorizon(
                UUID.randomUUID(), null, 7, baselineObs, AS_OF);

        assertEquals(ForecastModelType.HOLT, baseEval.selectedModel());
        assertEquals(8, baseEval.benchmarkComparison().testPointCount());

        // Perturb ALL observations in D_calib (days 120..159) and D_eval (days 160..199) wildly:
        // If benchmark selection touched D_calib or D_eval, benchmarkComparison / selectedModel would change!
        List<PriceObservationEntity> perturbedObs = new ArrayList<>(baselineObs);
        for (int i = 120; i < 200; i++) {
            PriceObservationEntity orig = perturbedObs.get(i);
            BigDecimal wildPrice = (i % 2 == 0) ? new BigDecimal("500.00") : new BigDecimal("10.00");
            perturbedObs.set(i, obs(orig.getId(), wildPrice.toPlainString(),
                    orig.getObservedAt(), orig.getCreatedAt(), "LIVE", "VERIFIED"));
        }

        HorizonEvaluationResult perturbedEval = ForecastEvaluationHarness.evaluateHorizon(
                UUID.randomUUID(), null, 7, perturbedObs, AS_OF);

        assertEquals(baseEval.selectedModel(), perturbedEval.selectedModel());
        assertEquals(baseEval.benchmarkComparison(), perturbedEval.benchmarkComparison());
        assertEquals(baseEval.fittedHoltModel(), perturbedEval.fittedHoltModel());

        // Short training partition (100 days -> D_train=60, val=[30..60) -> 4 origins < 5) -> safe fallback
        List<PriceObservationEntity> shortTrainObs = dailyLinearSeries(100, 100.0, 1.0);
        HorizonEvaluationResult shortBench = ForecastEvaluationHarness.evaluateHorizon(
                UUID.randomUUID(), null, 7, shortTrainObs, AS_OF);
        assertEquals(ForecastModelType.NAIVE_DRIFT, shortBench.selectedModel());
        assertEquals(4, shortBench.benchmarkComparison().testPointCount());
        assertEquals("INSUFFICIENT_BENCHMARK_POINTS", shortBench.benchmarkComparison().fallbackReason());
    }

    private List<PriceObservationEntity> dailyLinearSeries(int days, double startPrice, double dailySlope) {
        LocalDate start = LocalDate.of(2026, 1, 1);
        List<PriceObservationEntity> list = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            Instant ts = start.plusDays(i).atTime(12, 0).toInstant(ZoneOffset.UTC);
            BigDecimal price = BigDecimal.valueOf(startPrice + i * dailySlope);
            list.add(obs(UUID.randomUUID(), price.toPlainString(), ts, ts, "LIVE", "VERIFIED"));
        }
        return list;
    }

    private PriceObservationEntity obs(UUID id, String price, Instant observedAt, Instant createdAt,
                                       String provenance, String verification) {
        return PriceObservationEntity.builder()
                .id(id)
                .canonicalPrice(new BigDecimal(price))
                .canonicalCurrency("USD")
                .observedAt(observedAt)
                .createdAt(createdAt)
                .provenanceType(provenance)
                .verificationStatus(verification)
                .build();
    }
}
