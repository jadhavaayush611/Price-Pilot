package com.pricepilot.seasonality;

import com.pricepilot.priceobservation.PriceObservationEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EmpiricalSeasonalityEstimatorUnitTest {

    private static final Instant AS_OF = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    @DisplayName("M < 3 abstains; M = 3 computes exact Wilcoxon p=0.25 > 0.05 and abstains honestly")
    void smallOccurrenceCountsAbstain() {
        List<ShoppingEventEntity> twoEvents = buildEvents("Black Friday", MarketRegion.US, 2, 2020);
        List<PriceObservationEntity> obs2 = buildPairedObservations(twoEvents, "US", 100.0, 80.0);

        var res2 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, twoEvents, obs2, AS_OF);
        var final2 = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(res2)).get(0);
        assertEquals(2, final2.eligibleOccurrenceCount());
        assertEquals(SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES, final2.status());
        assertEquals(0, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT.compareTo(final2.estimatedDiscountPercent()));

        List<ShoppingEventEntity> threeEvents = buildEvents("Black Friday", MarketRegion.US, 3, 2020);
        List<PriceObservationEntity> obs3 = buildPairedObservations(threeEvents, "US", 100.0, 80.0);

        var res3 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, threeEvents, obs3, AS_OF);
        var final3 = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(res3)).get(0);
        assertEquals(3, final3.eligibleOccurrenceCount());
        assertEquals(0.25, final3.rawPValue(), 1e-6);
        assertEquals(SeasonalityImpactStatus.STATISTICALLY_INSIGNIFICANT, final3.status());
        assertEquals(0, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT.compareTo(final3.estimatedDiscountPercent()));
    }

    @Test
    @DisplayName("M >= 6 with >= 5% drop, p <= 0.05, q <= 0.05 produces deterministic empirical discount")
    void sufficientOccurrencesWithSignificantDropEmitsDiscount() {
        List<ShoppingEventEntity> sixEvents = buildEvents("Black Friday", MarketRegion.US, 6, 2018);
        List<PriceObservationEntity> obs6 = buildPairedObservations(sixEvents, "US", 100.0, 85.0);

        var raw1 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, sixEvents, obs6, AS_OF);
        var raw2 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, sixEvents, obs6, AS_OF);
        var final1 = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(raw1)).get(0);
        var final2 = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(raw2)).get(0);

        assertEquals(final1, final2);
        assertEquals(6, final1.eligibleOccurrenceCount());
        assertEquals(0.03125, final1.rawPValue(), 1e-6);
        assertEquals(0.03125, final1.bhAdjustedQValue(), 1e-6);
        assertEquals(SeasonalityImpactStatus.ESTIMATED_DISCOUNT, final1.status());
        assertEquals(0, new BigDecimal("15.00").compareTo(final1.estimatedDiscountPercent()));
    }

    @Test
    @DisplayName("Effect < 5% produces zero discount; non-discount direction produces zero discount")
    void effectThresholdAndDirectionGuards() {
        List<ShoppingEventEntity> sixEvents = buildEvents("Black Friday", MarketRegion.US, 6, 2018);

        List<PriceObservationEntity> smallDropObs = buildPairedObservations(sixEvents, "US", 100.0, 97.0);
        var smallRaw = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, sixEvents, smallDropObs, AS_OF);
        var smallFinal = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(smallRaw)).get(0);
        assertEquals(SeasonalityImpactStatus.EFFECT_BELOW_THRESHOLD, smallFinal.status());
        assertEquals(0, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT.compareTo(smallFinal.estimatedDiscountPercent()));

        List<PriceObservationEntity> hikeObs = buildPairedObservations(sixEvents, "US", 100.0, 110.0);
        var hikeRaw = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, sixEvents, hikeObs, AS_OF);
        var hikeFinal = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(hikeRaw)).get(0);
        assertEquals(SeasonalityImpactStatus.NON_DISCOUNT_DIRECTION, hikeFinal.status());
        assertEquals(0, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT.compareTo(hikeFinal.estimatedDiscountPercent()));
    }

    @Test
    @DisplayName("Benjamini-Hochberg FDR rejects borderline p when multiple categories fail")
    void benjaminiHochbergFdrGate() {
        List<ShoppingEventEntity> sixEvents = buildEvents("Black Friday", MarketRegion.US, 6, 2018);
        List<PriceObservationEntity> dropObs = buildPairedObservations(sixEvents, "US", 100.0, 80.0);
        List<PriceObservationEntity> flatObs = buildMixedSignObservations(sixEvents, "US");

        var cat1 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Laptop", MarketRegion.US, sixEvents, dropObs, AS_OF);
        var cat2 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Mouse", MarketRegion.US, sixEvents, flatObs, AS_OF);
        var cat3 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Monitor", MarketRegion.US, sixEvents, flatObs, AS_OF);
        var cat4 = EmpiricalSeasonalityEstimator.evaluateCategoryRaw("Tablet", MarketRegion.US, sixEvents, flatObs, AS_OF);

        var results = EmpiricalSeasonalityEstimator.applyBenjaminiHochbergAndGates(List.of(cat1, cat2, cat3, cat4));
        assertEquals(SeasonalityImpactStatus.FDR_NOT_SIGNIFICANT, results.get(0).status());
        assertEquals(0.125, results.get(0).bhAdjustedQValue(), 1e-6);
        assertEquals(0, EmpiricalSeasonalityEstimator.ZERO_DISCOUNT.compareTo(results.get(0).estimatedDiscountPercent()));
    }

    @Test
    @DisplayName("Same-series duplicates, overlapping windows, and SIMULATED/UNVERIFIED observations excluded")
    void deduplicationOverlapIncompleteAndAdr17Isolation() {
        List<ShoppingEventEntity> events = new ArrayList<>(buildEvents("Black Friday", MarketRegion.US, 6, 2018));
        events.add(events.get(0)); // Duplicate 2018 occurrence
        events.add(ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("overlap-bf-2018")
                .name("Black Friday")
                .eventType(ShoppingEventType.RETAIL_SALE)
                .region(MarketRegion.US)
                .occurrenceYear(2019) // Different year key, overlapping 1-day window 12h after 2018
                .startTimeUtc(events.get(0).getEndTimeUtc().plus(12, ChronoUnit.HOURS))
                .endTimeUtc(events.get(0).getEndTimeUtc().plus(36, ChronoUnit.HOURS))
                .timezone("America/New_York")
                .targetCategories(List.of("Laptop"))
                .provenanceType("CURATED_STATIC")
                .verificationStatus("VERIFIED")
                .sourceIdentifier("test")
                .build());

        List<PriceObservationEntity> obs = new ArrayList<>(buildPairedObservations(events.subList(0, 6), "US", 100.0, 85.0));
        obs.add(PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .marketRegion("US")
                .canonicalPrice(new BigDecimal("1.00"))
                .observedAt(events.get(0).getStartTimeUtc().plus(1, ChronoUnit.HOURS))
                .provenanceType("SIMULATED")
                .verificationStatus("UNVERIFIED")
                .build());
        obs.add(PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .marketRegion("US")
                .canonicalPrice(new BigDecimal("1.00"))
                .observedAt(events.get(1).getStartTimeUtc().plus(1, ChronoUnit.HOURS))
                .provenanceType("LIVE")
                .verificationStatus("UNVERIFIED")
                .build());

        var raw = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw("Laptop", "Black Friday", MarketRegion.US, events, obs, AS_OF);
        assertEquals(6, raw.pairedEffects().size());
        assertEquals(0, new BigDecimal("15.00").compareTo(raw.meanEffectPercent()));
    }

    @Test
    @DisplayName("Authoritative region isolation: US/IN/GLOBAL/NULL strictly isolated and currency cannot override region")
    void authoritativeRegionIsolationAndCurrencyGuard() {
        List<ShoppingEventEntity> usEvents = buildEvents("Black Friday", MarketRegion.US, 6, 2018);
        List<ShoppingEventEntity> inEvents = buildEvents("Diwali", MarketRegion.IN, 6, 2018);
        List<ShoppingEventEntity> globalEvents = buildEvents("New Year's Day", MarketRegion.GLOBAL, 6, 2018);

        // Observations tagged US (even with rawCurrency=INR) must not enter IN or GLOBAL
        List<PriceObservationEntity> usObsWithInrCurrency = new ArrayList<>();
        for (ShoppingEventEntity ev : inEvents) {
            usObsWithInrCurrency.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion("US")
                    .rawCurrency("INR")
                    .canonicalPrice(new BigDecimal("100.00"))
                    .observedAt(ev.getStartTimeUtc().minus(12, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
            usObsWithInrCurrency.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion("US")
                    .rawCurrency("INR")
                    .canonicalPrice(new BigDecimal("70.00"))
                    .observedAt(ev.getStartTimeUtc().plus(6, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
        }
        var inWithUsObs = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "Diwali", MarketRegion.IN, inEvents, usObsWithInrCurrency, AS_OF);
        assertEquals(0, inWithUsObs.pairedEffects().size());
        assertEquals(SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES, inWithUsObs.preFdrStatus());

        // Null/unknown region observations are excluded from US, IN, and GLOBAL
        List<PriceObservationEntity> nullRegionObs = buildPairedObservations(usEvents, null, 100.0, 70.0);
        var usWithNull = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "Black Friday", MarketRegion.US, usEvents, nullRegionObs, AS_OF);
        assertEquals(0, usWithNull.pairedEffects().size());

        // GLOBAL observations only enter GLOBAL, never US
        List<PriceObservationEntity> globalObs = buildPairedObservations(globalEvents, "GLOBAL", 100.0, 80.0);
        var usWithGlobalObs = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "New Year's Day", MarketRegion.US, usEvents, globalObs, AS_OF);
        assertEquals(0, usWithGlobalObs.pairedEffects().size());

        var globalWithGlobalObs = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "New Year's Day", MarketRegion.GLOBAL, globalEvents, globalObs, AS_OF);
        assertEquals(6, globalWithGlobalObs.pairedEffects().size());
        assertEquals(SeasonalityImpactStatus.ESTIMATED_DISCOUNT, globalWithGlobalObs.preFdrStatus());
    }

    @Test
    @DisplayName("Cross-event independence: Thanksgiving does not shadow Black Friday/Cyber Monday; GIF does not shadow Diwali")
    void crossEventIndependencePreserved() {
        List<ShoppingEventEntity> usEvents = new ArrayList<>();
        usEvents.addAll(buildEvents("Thanksgiving", MarketRegion.US, 6, 2018, 11, 26, 24));
        usEvents.addAll(buildEvents("Black Friday", MarketRegion.US, 6, 2018, 11, 27, 24));
        usEvents.addAll(buildEvents("Cyber Monday", MarketRegion.US, 6, 2018, 11, 30, 24));

        // Put discount observations only on Black Friday & Cyber Monday (flat on Thanksgiving)
        List<PriceObservationEntity> usObs = new ArrayList<>();
        usObs.addAll(buildPairedObservations(
                usEvents.stream().filter(e -> e.getName().equals("Black Friday")).toList(), "US", 100.0, 80.0));
        usObs.addAll(buildPairedObservations(
                usEvents.stream().filter(e -> e.getName().equals("Cyber Monday")).toList(), "US", 100.0, 82.0));

        var bf = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "Black Friday", MarketRegion.US, usEvents, usObs, AS_OF);
        var cm = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "Cyber Monday", MarketRegion.US, usEvents, usObs, AS_OF);
        assertEquals(6, bf.pairedEffects().size());
        assertEquals(6, cm.pairedEffects().size());
        assertEquals(SeasonalityImpactStatus.ESTIMATED_DISCOUNT, bf.preFdrStatus());
        assertEquals(SeasonalityImpactStatus.ESTIMATED_DISCOUNT, cm.preFdrStatus());

        List<ShoppingEventEntity> inEvents = new ArrayList<>();
        inEvents.addAll(buildEvents("Great Indian Festival", MarketRegion.IN, 6, 2018, 9, 26, 33 * 24));
        inEvents.addAll(buildEvents("Diwali", MarketRegion.IN, 6, 2018, 10, 31, 24));
        List<PriceObservationEntity> diwaliObs = buildPairedObservations(
                inEvents.stream().filter(e -> e.getName().equals("Diwali")).toList(), "IN", 100.0, 85.0);

        var diwali = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                "Laptop", "Diwali", MarketRegion.IN, inEvents, diwaliObs, AS_OF);
        assertEquals(6, diwali.pairedEffects().size());
        assertEquals(SeasonalityImpactStatus.ESTIMATED_DISCOUNT, diwali.preFdrStatus());
    }

    @Test
    @DisplayName("Equal-duration half-open baseline windows for 1-day, 14-day, and 33-day events without extrapolation")
    void equalDurationHalfOpenWindows() {
        for (int days : List.of(1, 14, 33)) {
            List<ShoppingEventEntity> events = buildEvents("Event-" + days + "d", MarketRegion.IN, 6, 2018, 10, 1, days * 24);
            List<PriceObservationEntity> obs = new ArrayList<>();
            for (ShoppingEventEntity ev : events) {
                // Place baseline obs at t0 - D + 1h (inside [t0 - D, t0), outside 14d if D=33!)
                obs.add(PriceObservationEntity.builder()
                        .id(UUID.randomUUID())
                        .marketRegion("IN")
                        .canonicalPrice(new BigDecimal("100.00"))
                        .observedAt(ev.getStartTimeUtc().minus(days * 24L - 1, ChronoUnit.HOURS))
                        .provenanceType("LIVE")
                        .verificationStatus("VERIFIED")
                        .build());
                // Place event obs at t0 + D - 1h (inside [t0, t0 + D))
                obs.add(PriceObservationEntity.builder()
                        .id(UUID.randomUUID())
                        .marketRegion("IN")
                        .canonicalPrice(new BigDecimal("85.00"))
                        .observedAt(ev.getEndTimeUtc().minus(1, ChronoUnit.HOURS))
                        .provenanceType("LIVE")
                        .verificationStatus("VERIFIED")
                        .build());
            }
            var res = EmpiricalSeasonalityEstimator.evaluateCategorySeriesRaw(
                    "Laptop", "Event-" + days + "d", MarketRegion.IN, events, obs, AS_OF);
            assertEquals(6, res.pairedEffects().size(), "Failed for " + days + "-day window");
            assertEquals(0, new BigDecimal("15.00").compareTo(res.meanEffectPercent()));
        }
    }

    @Test
    @DisplayName("IANA ZoneId validation rejects invalid timezones and accepts valid zones")
    void timezoneValidation() {
        ShoppingEventEntity valid = ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("valid-tz")
                .name("Test")
                .eventType(ShoppingEventType.HOLIDAY)
                .region(MarketRegion.US)
                .occurrenceYear(2026)
                .startTimeUtc(Instant.parse("2026-11-27T05:00:00Z"))
                .endTimeUtc(Instant.parse("2026-11-28T05:00:00Z"))
                .timezone("America/New_York")
                .targetCategories(List.of("Laptop"))
                .sourceIdentifier("test")
                .build();
        assertDoesNotThrow(valid::validateAndTimestamp);

        ShoppingEventEntity invalid = ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("invalid-tz")
                .name("Test")
                .eventType(ShoppingEventType.HOLIDAY)
                .region(MarketRegion.US)
                .occurrenceYear(2026)
                .startTimeUtc(Instant.parse("2026-11-27T05:00:00Z"))
                .endTimeUtc(Instant.parse("2026-11-28T05:00:00Z"))
                .timezone("Not/A_Timezone")
                .targetCategories(List.of("Laptop"))
                .sourceIdentifier("test")
                .build();
        assertThrows(IllegalArgumentException.class, invalid::validateAndTimestamp);
    }

    @Test
    @DisplayName("Wilcoxon n > 15 normal approximation branch computes valid two-sided p-value")
    void wilcoxonNormalApproximationBranch() {
        double[] diffs = new double[16];
        for (int i = 0; i < 16; i++) {
            diffs[i] = 10.0 + i;
        }
        double p = EmpiricalSeasonalityEstimator.wilcoxonSignedRankTwoSidedPValue(diffs);
        assertTrue(p > 0.0 && p < 0.001, "Expected p < 0.001 for 16 strictly positive differences, got " + p);
    }

    private List<ShoppingEventEntity> buildEvents(String name, MarketRegion region, int count, int startYear) {
        return buildEvents(name, region, count, startYear, 11, 25, 24);
    }

    private List<ShoppingEventEntity> buildEvents(
            String name, MarketRegion region, int count, int startYear, int month, int day, int durationHours) {
        List<ShoppingEventEntity> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int year = startYear + i;
            Instant start = Instant.parse(String.format("%04d-%02d-%02dT05:00:00Z", year, month, day));
            Instant end = start.plus(durationHours, ChronoUnit.HOURS);
            list.add(ShoppingEventEntity.builder()
                    .id(UUID.randomUUID())
                    .eventKey(region.name().toLowerCase() + "-" + name.toLowerCase().replace(" ", "-") + "-" + year)
                    .name(name)
                    .eventType(ShoppingEventType.RETAIL_SALE)
                    .region(region)
                    .occurrenceYear(year)
                    .startTimeUtc(start)
                    .endTimeUtc(end)
                    .timezone("America/New_York")
                    .targetCategories(List.of("Laptop", "Mouse", "Monitor", "Tablet"))
                    .provenanceType("CURATED_STATIC")
                    .verificationStatus("VERIFIED")
                    .sourceIdentifier("test-seed-" + year)
                    .build());
        }
        return list;
    }

    private List<PriceObservationEntity> buildPairedObservations(
            List<ShoppingEventEntity> events, String marketRegion, double baselinePrice, double eventPrice) {
        List<PriceObservationEntity> list = new ArrayList<>();
        for (ShoppingEventEntity ev : events) {
            list.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion(marketRegion)
                    .canonicalPrice(BigDecimal.valueOf(baselinePrice))
                    .observedAt(ev.getStartTimeUtc().minus(12, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
            list.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion(marketRegion)
                    .canonicalPrice(BigDecimal.valueOf(eventPrice))
                    .observedAt(ev.getStartTimeUtc().plus(6, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
        }
        return list;
    }

    private List<PriceObservationEntity> buildMixedSignObservations(List<ShoppingEventEntity> events, String marketRegion) {
        List<PriceObservationEntity> list = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            ShoppingEventEntity ev = events.get(i);
            double eventP = (i % 2 == 0) ? 95.0 : 105.0;
            list.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion(marketRegion)
                    .canonicalPrice(BigDecimal.valueOf(100.0))
                    .observedAt(ev.getStartTimeUtc().minus(12, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
            list.add(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .marketRegion(marketRegion)
                    .canonicalPrice(BigDecimal.valueOf(eventP))
                    .observedAt(ev.getStartTimeUtc().plus(6, ChronoUnit.HOURS))
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .build());
        }
        return list;
    }
}
