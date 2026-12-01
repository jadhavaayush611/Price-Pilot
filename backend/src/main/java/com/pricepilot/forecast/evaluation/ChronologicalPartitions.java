package com.pricepilot.forecast.evaluation;

import java.util.List;

/**
 * Non-overlapping 60/20/20 chronological partitions per ADR-05.
 */
public record ChronologicalPartitions(
        List<DailyPricePoint> train,
        List<DailyPricePoint> calibration,
        List<DailyPricePoint> evaluation,
        int trainDistinctGenuineDays,
        boolean sufficientTrainingDays
) {
}
