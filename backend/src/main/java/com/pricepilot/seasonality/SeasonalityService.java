package com.pricepilot.seasonality;

import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Orchestrates read-only shopping event calendar queries and ADR-07 empirical seasonality estimation.
 */
@Service
public class SeasonalityService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 100;

    private final ShoppingEventRepository shoppingEventRepository;
    private final PriceObservationRepository priceObservationRepository;
    private final Clock clock;

    @Autowired
    public SeasonalityService(
            ShoppingEventRepository shoppingEventRepository,
            PriceObservationRepository priceObservationRepository) {
        this(shoppingEventRepository, priceObservationRepository, Clock.systemUTC());
    }

    public SeasonalityService(
            ShoppingEventRepository shoppingEventRepository,
            PriceObservationRepository priceObservationRepository,
            Clock clock) {
        this.shoppingEventRepository = shoppingEventRepository;
        this.priceObservationRepository = priceObservationRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SeasonalityResponseDTO getSeasonality(
            String rawRegion,
            Boolean includeGlobal,
            String category,
            Instant from,
            Instant to,
            Integer limit) {
        MarketRegion region = (rawRegion == null || rawRegion.isBlank())
                ? MarketRegion.GLOBAL
                : MarketRegion.parseStrict(rawRegion);

        boolean includeGlobalFlag = includeGlobal == null || includeGlobal;
        int resolvedLimit = resolveLimit(limit);

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant windowStart = from != null ? from : now.minus(365, ChronoUnit.DAYS);
        Instant windowEnd = to != null ? to : now.plus(365, ChronoUnit.DAYS);
        if (windowEnd.isBefore(windowStart)) {
            throw new IllegalArgumentException("'to' timestamp must not be before 'from' timestamp");
        }

        List<MarketRegion> calendarRegions = (region == MarketRegion.GLOBAL || !includeGlobalFlag)
                ? List.of(region)
                : List.of(region, MarketRegion.GLOBAL);

        String cleanCategory = (category != null && !category.isBlank()) ? category.trim() : null;

        List<ShoppingEventEntity> rawCalendar = shoppingEventRepository
                .findByRegionsAndOverlappingWindow(calendarRegions, windowStart, windowEnd);

        List<SeasonalityResponseDTO.CalendarEventDTO> calendarDtos = rawCalendar.stream()
                .filter(e -> cleanCategory == null || (e.getTargetCategories() != null
                        && e.getTargetCategories().stream().anyMatch(c -> c != null && c.equalsIgnoreCase(cleanCategory))))
                .limit(resolvedLimit)
                .map(e -> new SeasonalityResponseDTO.CalendarEventDTO(
                        e.getId(),
                        e.getEventKey(),
                        e.getName(),
                        e.getEventType(),
                        e.getRegion(),
                        e.getOccurrenceYear(),
                        e.getStartTimeUtc(),
                        e.getEndTimeUtc(),
                        e.getTimezone(),
                        e.getTargetCategories(),
                        e.getProvenanceType(),
                        e.getSourceIdentifier()
                ))
                .toList();

        SeasonalityImpactResult empiricalImpact = null;
        if (cleanCategory != null) {
            empiricalImpact = estimateImpactWithBhFamily(region, cleanCategory, now);
        }

        return new SeasonalityResponseDTO(
                region,
                includeGlobalFlag,
                cleanCategory,
                calendarDtos,
                empiricalImpact,
                now
        );
    }

    private SeasonalityImpactResult estimateImpactWithBhFamily(MarketRegion region, String targetCategory, Instant asOf) {
        List<ShoppingEventEntity> historicalEvents =
                shoppingEventRepository.findCompletedHistoricalEventsByRegion(region, asOf);

        // Build the BH multiple-testing family across all (category, eventSeries) hypotheses in this region
        Set<String> familyCategories = new LinkedHashSet<>();
        familyCategories.add(targetCategory);
        Set<String> eventSeriesNames = new LinkedHashSet<>();
        for (ShoppingEventEntity ev : historicalEvents) {
            if (ev.getName() != null && !ev.getName().isBlank()) {
                eventSeriesNames.add(ev.getName().trim());
            }
            if (ev.getTargetCategories() != null) {
                for (String c : ev.getTargetCategories()) {
                    if (c != null && !c.isBlank()) {
                        familyCategories.add(c.trim());
                    }
                }
            }
        }

        if (eventSeriesNames.isEmpty()) {
            return new SeasonalityImpactResult(
                    targetCategory, region, 0, null, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT,
                    null, null, SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES,
                    "No historical occurrences available");
        }

        List<EmpiricalSeasonalityEstimator.CategoryRawEvaluation> rawEvaluations = new ArrayList<>();
        for (String cat : familyCategories) {
            List<PriceObservationEntity> obs =
                    priceObservationRepository.findEligibleObservationsForCategoryAndRegionAsOf(cat, region.name(), asOf);
            for (String eventName : eventSeriesNames) {
                rawEvaluations.add(EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                        cat, eventName, region, historicalEvents, obs, asOf));
            }
        }

        List<SeasonalityImpactResult> adjusted =
                EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(rawEvaluations);

        return adjusted.stream()
                .filter(r -> r.category().equalsIgnoreCase(targetCategory))
                .min(Comparator
                        .comparing((SeasonalityImpactResult r) -> r.status() == SeasonalityImpactStatus.ESTIMATED_DISCOUNT ? 0 : 1)
                        .thenComparing(SeasonalityImpactResult::estimatedDiscountPercent, Comparator.reverseOrder())
                        .thenComparing(SeasonalityImpactResult::eligibleOccurrenceCount, Comparator.reverseOrder())
                        .thenComparing(r -> r.bhAdjustedQValue() != null ? r.bhAdjustedQValue() : Double.MAX_VALUE))
                .orElse(new SeasonalityImpactResult(
                        targetCategory, region, 0, null, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT,
                        null, null, SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES,
                        "No historical occurrences available"));
    }

    private int resolveLimit(Integer limit) {
        int resolved = limit == null ? DEFAULT_LIMIT : limit;
        if (resolved < 1 || resolved > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        return resolved;
    }
}
