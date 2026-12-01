package com.pricepilot.forecast.evaluation;

/**
 * Point-forecasting models evaluated by WU-05 per ADR-05.
 */
public enum ForecastModelType {
    NAIVE_DRIFT,
    SES,
    HOLT
}
