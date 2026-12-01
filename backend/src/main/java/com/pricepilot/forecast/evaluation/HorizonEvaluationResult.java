package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Complete auditable evaluation result for a single product/seller/horizon.
 */
public record HorizonEvaluationResult(
        UUID evaluationRunId,
        UUID productId,
        UUID sellerId,
        int horizonDays,
        int trainingDistinctDays,
        boolean discontinuousSeries,
        boolean staleSeries,
        FittedForecastModel fittedHoltModel,
        FittedForecastModel fittedSesModel,
        BenchmarkComparisonResult benchmarkComparison,
        ForecastModelType selectedModel,
        BigDecimal currentOriginPrice,
        BigDecimal currentPointForecast,
        List<ResidualPoint> calibrationResiduals,
        List<ResidualPoint> evaluationResiduals,
        CalibrationResult calibrationResult,
        Instant evaluatedAt
) {
}
