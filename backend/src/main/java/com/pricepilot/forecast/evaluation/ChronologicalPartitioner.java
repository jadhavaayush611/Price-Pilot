package com.pricepilot.forecast.evaluation;

import java.util.ArrayList;
import java.util.List;

/**
 * Implements the ADR-05 60/20/20 chronological partition split and non-overlapping origin selection.
 * <p>
 * Rounding convention: {@code trainEnd = Math.round(totalDays * 0.60)} and
 * {@code calibEnd = Math.round(totalDays * 0.80)}, clamped so each partition is strictly disjoint
 * when {@code totalDays >= 3}. Training requires {@code >= 30} distinct genuine UTC observation days.
 */
public final class ChronologicalPartitioner {

    public static final int MIN_TRAINING_DISTINCT_DAYS = 30;

    private ChronologicalPartitioner() {
    }

    public static ChronologicalPartitions partition(ResampledDailySeries series) {
        if (series == null || series.points().size() < 3) {
            return new ChronologicalPartitions(List.of(), List.of(), List.of(), 0, false);
        }
        List<DailyPricePoint> points = series.points();
        int total = points.size();

        int trainEnd = Math.max(1, (int) Math.round(total * 0.60));
        if (trainEnd >= total - 1) {
            trainEnd = total - 2;
        }
        int calibEnd = Math.max(trainEnd + 1, (int) Math.round(total * 0.80));
        if (calibEnd >= total) {
            calibEnd = total - 1;
        }

        List<DailyPricePoint> train = List.copyOf(points.subList(0, trainEnd));
        List<DailyPricePoint> calib = List.copyOf(points.subList(trainEnd, calibEnd));
        List<DailyPricePoint> eval = List.copyOf(points.subList(calibEnd, total));

        int trainDistinct = (int) train.stream().filter(DailyPricePoint::actualObservation).count();
        boolean sufficientTrain = trainDistinct >= MIN_TRAINING_DISTINCT_DAYS;

        return new ChronologicalPartitions(train, calib, eval, trainDistinct, sufficientTrain);
    }

    public record TrainingValidationSplit(int fitEndIndex, int validationStartIndex, int validationEndIndex) {
    }

    /**
     * Splits the training partition {@code [0, trainSize)} into an initial parameter-fitting prefix
     * {@code [0, fitEndIndex)} and a later non-overlapping chronological validation segment
     * {@code [validationStartIndex, validationEndIndex)} for internal benchmark selection.
     */
    public static TrainingValidationSplit splitTrainingForBenchmark(int trainSize) {
        if (trainSize < 4) {
            return new TrainingValidationSplit(trainSize, trainSize, trainSize);
        }
        int fitEnd = Math.max(3, (int) Math.round(trainSize * 0.50));
        if (fitEnd >= trainSize) {
            fitEnd = trainSize - 1;
        }
        return new TrainingValidationSplit(fitEnd, fitEnd, trainSize);
    }

    /**
     * Generates non-overlapping forecast origin indices within {@code [partitionStart, partitionEnd)}
     * such that {@code origin_{i+1} >= origin_i + horizonDays} and target {@code origin_i + horizonDays < partitionEnd}.
     */
    public static List<Integer> selectNonOverlappingOrigins(int partitionStart, int partitionEnd, int horizonDays) {
        if (horizonDays <= 0) {
            throw new IllegalArgumentException("horizonDays must be positive");
        }
        if (partitionEnd - partitionStart <= horizonDays) {
            return List.of();
        }
        List<Integer> origins = new ArrayList<>();
        for (int origin = partitionStart; origin + horizonDays < partitionEnd; origin += horizonDays) {
            origins.add(origin);
        }
        return List.copyOf(origins);
    }
}
