package com.pricepilot.forecast.evaluation;

/**
 * Frozen model parameters fitted strictly on the training partition.
 */
public record FittedForecastModel(
        ForecastModelType modelType,
        double alpha,
        double beta,
        boolean fitted,
        String statusReason
) {
}
