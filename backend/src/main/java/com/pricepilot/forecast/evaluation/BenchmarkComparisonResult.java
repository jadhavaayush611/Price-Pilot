package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;

/**
 * Outcome of comparing Holt's Linear Trend against the Naive Drift benchmark on MAE.
 */
public record BenchmarkComparisonResult(
        BigDecimal holtMae,
        BigDecimal naiveDriftMae,
        int testPointCount,
        ForecastModelType selectedModel,
        String fallbackReason
) {
}
