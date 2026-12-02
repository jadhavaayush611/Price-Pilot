package com.pricepilot.seasonality;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read-only response contract for {@code GET /api/v1/intelligence/seasonality}.
 * Separates factual calendar entries from empirical impact estimates.
 */
public record SeasonalityResponseDTO(
        MarketRegion requestedRegion,
        boolean includeGlobalCalendar,
        String requestedCategory,
        List<CalendarEventDTO> calendarEvents,
        SeasonalityImpactResult empiricalImpact,
        Instant generatedAt
) {
    public record CalendarEventDTO(
            UUID id,
            String eventKey,
            String name,
            ShoppingEventType eventType,
            MarketRegion region,
            int occurrenceYear,
            Instant startTimeUtc,
            Instant endTimeUtc,
            String timezone,
            List<String> targetCategories,
            String provenanceType,
            String sourceIdentifier
    ) {
    }
}
