package com.pricepilot.forecast.evaluation;

import com.pricepilot.priceobservation.PriceObservationEntity;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure, deterministic Daily UTC Zero-Order Hold (Forward Fill) resampler.
 * <p>
 * Convention: Each UTC calendar date {@code D} represents the end-of-day state at {@code D 23:59:59Z}.
 * Only ADR-17 eligible observations ({@code provenanceType != 'SIMULATED'} and
 * {@code verificationStatus == 'VERIFIED'}) with {@code observedAt <= asOf} are included.
 * Duplicate same-day observations resolve to the latest {@code observedAt}; same-second ties
 * resolve deterministically by {@code createdAt DESC, id DESC}.
 */
public final class UtcDailySeriesResampler {

    public static final long DISCONTINUITY_GAP_DAYS = 14L;
    public static final long FRESHNESS_MAX_HOURS = 168L;

    private UtcDailySeriesResampler() {
    }

    public static ResampledDailySeries resample(List<PriceObservationEntity> rawObservations, Instant asOf) {
        if (asOf == null) {
            throw new IllegalArgumentException("asOf must not be null");
        }
        if (rawObservations == null || rawObservations.isEmpty()) {
            return new ResampledDailySeries(List.of(), 0, 0L, false, true, null);
        }

        List<PriceObservationEntity> eligible = rawObservations.stream()
                .filter(o -> o != null
                        && o.getObservedAt() != null
                        && o.getCanonicalPrice() != null
                        && o.getCanonicalPrice().compareTo(BigDecimal.ZERO) >= 0
                        && !"SIMULATED".equalsIgnoreCase(o.getProvenanceType())
                        && "VERIFIED".equalsIgnoreCase(o.getVerificationStatus())
                        && !o.getObservedAt().isAfter(asOf))
                .sorted(Comparator
                        .comparing(PriceObservationEntity::getObservedAt)
                        .thenComparing(
                                (PriceObservationEntity o) -> o.getCreatedAt() != null ? o.getCreatedAt() : Instant.EPOCH,
                                Comparator.reverseOrder())
                        .thenComparing(
                                (PriceObservationEntity o) -> o.getId() != null ? o.getId() : new UUID(0L, 0L),
                                Comparator.reverseOrder()))
                .toList();

        if (eligible.isEmpty()) {
            return new ResampledDailySeries(List.of(), 0, 0L, false, true, null);
        }

        // For each UTC date, keep the winning end-of-day observation:
        // latest observedAt wins; within the same second, earlier in sorted list (createdAt DESC, id DESC) wins.
        Map<LocalDate, PriceObservationEntity> byDate = new LinkedHashMap<>();
        for (PriceObservationEntity obs : eligible) {
            LocalDate date = obs.getObservedAt().atZone(ZoneOffset.UTC).toLocalDate();
            PriceObservationEntity existing = byDate.get(date);
            if (existing == null || obs.getObservedAt().isAfter(existing.getObservedAt())) {
                byDate.put(date, obs);
            }
        }

        List<LocalDate> actualDates = new ArrayList<>(byDate.keySet());
        long longestGap = 0L;
        for (int i = 1; i < actualDates.size(); i++) {
            long gap = ChronoUnit.DAYS.between(actualDates.get(i - 1), actualDates.get(i));
            if (gap > longestGap) {
                longestGap = gap;
            }
        }
        boolean discontinuous = longestGap > DISCONTINUITY_GAP_DAYS;

        LocalDate firstDate = actualDates.get(0);
        LocalDate lastDate = actualDates.get(actualDates.size() - 1);

        List<DailyPricePoint> dailyPoints = new ArrayList<>();
        PriceObservationEntity lastKnown = null;
        for (LocalDate d = firstDate; !d.isAfter(lastDate); d = d.plusDays(1)) {
            PriceObservationEntity actual = byDate.get(d);
            if (actual != null) {
                lastKnown = actual;
                dailyPoints.add(new DailyPricePoint(d, actual.getCanonicalPrice(), true, actual.getObservedAt()));
            } else if (lastKnown != null) {
                dailyPoints.add(new DailyPricePoint(d, lastKnown.getCanonicalPrice(), false, lastKnown.getObservedAt()));
            }
        }

        Instant latestObservedAt = eligible.get(eligible.size() - 1).getObservedAt();
        boolean stale = Duration.between(latestObservedAt, asOf).toHours() > FRESHNESS_MAX_HOURS;

        return new ResampledDailySeries(
                List.copyOf(dailyPoints),
                actualDates.size(),
                longestGap,
                discontinuous,
                stale,
                latestObservedAt
        );
    }
}
