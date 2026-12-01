package com.pricepilot.forecast;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Authenticated REST endpoint for WU-04 price forecasts / trend estimates.
 * Protected by SecurityConfig's default authenticated catch-all rule.
 */
@RestController
@RequestMapping("/api/v1/intelligence/forecasts")
public class ForecastController {

    private final ForecastingService forecastingService;

    public ForecastController(ForecastingService forecastingService) {
        this.forecastingService = forecastingService;
    }

    @GetMapping("/{productId}")
    public ResponseEntity<ForecastResult> getForecast(
            @PathVariable UUID productId,
            @RequestParam(required = false) UUID sellerId,
            @RequestParam(required = false) Integer horizonDays) {
        ForecastResult result = forecastingService.generateForecast(productId, sellerId, horizonDays);
        return ResponseEntity.ok(result);
    }
}
