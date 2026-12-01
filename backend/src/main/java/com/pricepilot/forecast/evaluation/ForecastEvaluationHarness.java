package com.pricepilot.forecast.evaluation;

import com.pricepilot.priceobservation.PriceObservationEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure, leakage-safe walk-forward evaluation harness implementing ADR-05.
 * Completely independent of Spring MVC, JPA, scheduling, and database I/O.
 */
public final class ForecastEvaluationHarness {

    public static final String ALGORITHM_VERSION = "wu05-v1.0";

    private ForecastEvaluationHarness() {
    }

    public static HorizonEvaluationResult evaluateHorizon(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            List<PriceObservationEntity> rawObservations,
            Instant asOf) {
        if (productId == null) {
            throw new IllegalArgumentException("productId must not be null");
        }
        if (horizonDays != 7 && horizonDays != 14 && horizonDays != 30) {
            throw new IllegalArgumentException("horizonDays must be 7, 14, or 30");
        }
        if (asOf == null) {
            throw new IllegalArgumentException("asOf must not be null");
        }

        UUID runId = UUID.randomUUID();
        ResampledDailySeries series = UtcDailySeriesResampler.resample(rawObservations, asOf);
        ChronologicalPartitions partitions = ChronologicalPartitioner.partition(series);

        if (!partitions.sufficientTrainingDays()) {
            CalibrationResult abstained = CalibrationEngine.calibrateAndValidate(
                    null, null, List.of(), List.of(), asOf);
            return new HorizonEvaluationResult(
                    runId, productId, sellerId, horizonDays,
                    partitions.trainDistinctGenuineDays(),
                    series.discontinuous(), series.stale(),
                    null, null, null, ForecastModelType.NAIVE_DRIFT,
                    null, null, List.of(), List.of(), abstained, asOf
            );
        }

        List<DailyPricePoint> fullPoints = series.points();
        int trainSize = partitions.train().size();
        int calibSize = partitions.calibration().size();
        int evalStart = trainSize + calibSize;
        int totalSize = fullPoints.size();

        // Internal chronological fit/validation split strictly within D_train (never touching D_calib or D_eval)
        ChronologicalPartitioner.TrainingValidationSplit trainSplit =
                ChronologicalPartitioner.splitTrainingForBenchmark(trainSize);
        FittedForecastModel holtForBenchmark = PointForecastModels.fitHolt(
                fullPoints.subList(0, trainSplit.fitEndIndex()));
        List<Integer> trainBenchmarkOrigins = ChronologicalPartitioner.selectNonOverlappingOrigins(
                trainSplit.validationStartIndex(), trainSplit.validationEndIndex(), horizonDays);

        // Benchmark Holt vs Naive Drift strictly on D_train validation segment
        BenchmarkComparisonResult benchmark = PointForecastModels.benchmarkHoltAgainstNaive(
                fullPoints, trainBenchmarkOrigins, horizonDays, holtForBenchmark);

        // Fit final candidate models strictly on full D_train and freeze selection before D_calib
        FittedForecastModel holt = PointForecastModels.fitHolt(partitions.train());
        FittedForecastModel ses = PointForecastModels.fitSes(partitions.train());

        ForecastModelType selectedType = benchmark.selectedModel();
        FittedForecastModel selectedModel = selectedType == ForecastModelType.HOLT
                ? holt
                : new FittedForecastModel(ForecastModelType.NAIVE_DRIFT, 0, 0, true, benchmark.fallbackReason());

        // Non-overlapping origins strictly within D_calib and D_eval
        List<Integer> calibOrigins = ChronologicalPartitioner.selectNonOverlappingOrigins(
                trainSize, evalStart, horizonDays);
        List<Integer> evalOrigins = ChronologicalPartitioner.selectNonOverlappingOrigins(
                evalStart, totalSize, horizonDays);

        List<ResidualPoint> calibResiduals = generateResiduals(
                productId, sellerId, horizonDays, fullPoints, calibOrigins, selectedModel);
        List<ResidualPoint> evalResiduals = generateResiduals(
                productId, sellerId, horizonDays, fullPoints, evalOrigins, selectedModel);

        int lastIdx = totalSize - 1;
        BigDecimal currentOriginPrice = fullPoints.get(lastIdx).priceUsd();
        BigDecimal currentPointForecast = PointForecastModels.forecastAtOrigin(
                fullPoints, lastIdx, horizonDays, selectedModel);

        CalibrationResult calibrationResult = CalibrationEngine.calibrateAndValidate(
                currentPointForecast, currentOriginPrice, calibResiduals, evalResiduals, asOf);

        return new HorizonEvaluationResult(
                runId,
                productId,
                sellerId,
                horizonDays,
                partitions.trainDistinctGenuineDays(),
                series.discontinuous(),
                series.stale(),
                holt,
                ses,
                benchmark,
                selectedType,
                currentOriginPrice,
                currentPointForecast,
                calibResiduals,
                evalResiduals,
                calibrationResult,
                asOf
        );
    }

    private static List<ResidualPoint> generateResiduals(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            List<DailyPricePoint> fullPoints,
            List<Integer> origins,
            FittedForecastModel model) {
        List<ResidualPoint> residuals = new ArrayList<>(origins.size());
        for (int origin : origins) {
            int target = origin + horizonDays;
            DailyPricePoint originPt = fullPoints.get(origin);
            DailyPricePoint targetPt = fullPoints.get(target);
            BigDecimal predicted = PointForecastModels.forecastAtOrigin(fullPoints, origin, horizonDays, model);
            BigDecimal actual = targetPt.priceUsd();
            BigDecimal error = actual.subtract(predicted);
            residuals.add(new ResidualPoint(
                    productId,
                    sellerId,
                    horizonDays,
                    model.modelType(),
                    originPt.utcDate(),
                    targetPt.utcDate(),
                    originPt.priceUsd(),
                    actual,
                    predicted,
                    error
            ));
        }
        return List.copyOf(residuals);
    }
}
