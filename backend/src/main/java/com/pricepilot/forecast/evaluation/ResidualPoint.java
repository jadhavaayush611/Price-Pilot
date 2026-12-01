package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Single out-of-sample walk-forward residual {@code e(t+h) = Y(t+h) - Y_hat(t+h)}.
 */
public record ResidualPoint(
        UUID productId,
        UUID sellerId,
        int horizonDays,
        ForecastModelType modelType,
        LocalDate originDate,
        LocalDate targetDate,
        BigDecimal originPrice,
        BigDecimal actualPrice,
        BigDecimal predictedPrice,
        BigDecimal residual
) {
}
