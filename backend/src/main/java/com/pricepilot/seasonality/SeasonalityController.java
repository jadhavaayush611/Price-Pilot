package com.pricepilot.seasonality;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Authenticated, strictly read-only REST endpoint for shopping event calendars
 * and empirical seasonality impact estimates (WU-06 / ADR-07).
 */
@RestController
@RequestMapping("/api/v1/intelligence/seasonality")
public class SeasonalityController {

    private final SeasonalityService seasonalityService;

    public SeasonalityController(SeasonalityService seasonalityService) {
        this.seasonalityService = seasonalityService;
    }

    @GetMapping
    public ResponseEntity<SeasonalityResponseDTO> getSeasonality(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Boolean includeGlobal,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(
                seasonalityService.getSeasonality(region, includeGlobal, category, from, to, limit));
    }
}
