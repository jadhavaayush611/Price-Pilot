package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;

/**
 * Lower and upper prediction interval bounds for a given nominal coverage level.
 */
public record PredictionInterval(
        double nominalCoverage,
        BigDecimal lowerBound,
        BigDecimal upperBound
) {
}
