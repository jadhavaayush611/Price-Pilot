package com.pricepilot.forecast;

import java.util.UUID;

/**
 * Service SPI for generating product-wide or seller-specific price forecasts/trend estimates
 * from ADR-17 eligible canonical observations.
 */
public interface ForecastingService {

    /**
     * Generates a forecast/trend estimate for the specified product and optional seller.
     *
     * @param productId   required product UUID.
     * @param sellerId    optional seller UUID; {@code null} aggregates all eligible verified sellers for the product.
     * @param horizonDays optional API compatibility horizon in {7, 14, 30}; defaults to 7.
     * @return deterministic {@link ForecastResult}.
     */
    ForecastResult generateForecast(UUID productId, UUID sellerId, Integer horizonDays);
}
