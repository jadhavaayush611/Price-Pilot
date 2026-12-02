package com.pricepilot.seasonality;

import com.pricepilot.forecast.evaluation.StatisticalDiagnostics;
import com.pricepilot.priceobservation.PriceObservationEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Pure, deterministic empirical seasonality estimator implementing ADR-07.
 * <p>
 * Methodology:
 * <ul>
 *   <li>Authoritative region isolation: only ADR-17 eligible observations whose explicit
 *       {@code marketRegion} matches the target {@link MarketRegion} enter estimation.
 *       Observations with {@code NULL}/unknown region are strictly excluded.</li>
 *   <li>Independent event series: each named event series (e.g. Thanksgiving, Black Friday,
 *       Cyber Monday, Diwali, Great Indian Festival) is evaluated independently so an earlier
 *       event never suppresses a distinct later event in the same region. Within a series,
 *       occurrences are deduplicated by {@code (normalizedName, region, occurrenceYear)} and
 *       occurrences with overlapping {@code [t0 - D, t0 + D)} windows are excluded.</li>
 *   <li>Equal-duration half-open windows: for event start {@code t0} and duration
 *       {@code D = endTimeUtc - startTimeUtc}, baseline is {@code [t0 - D, t0)} and event is
 *       {@code [t0, t0 + D)}. Missing observations are never extrapolated.</li>
 *   <li>Estimand note: Wilcoxon signed-rank inference operates on paired occurrence-level
 *       USD differences {@code d_k = baselineMean_k - eventMean_k}, while the effect-size gate
 *       averages per-occurrence relative percentage reductions
 *       {@code (baselineMean_k - eventMean_k) / baselineMean_k * 100}. Under multi-year
 *       price-level drift, absolute USD differences weight higher-price years more heavily in
 *       rank magnitudes, while directionality (sign) remains identical whenever baselineMean &gt; 0.</li>
 *   <li>Multiple-testing correction: Benjamini-Hochberg FDR across all testable
 *       (category, eventSeries) hypotheses in the region.</li>
 *   <li>Gates: {@code M >= 3} (note {@code M >= 6} is mathematically required for two-sided
 *       Wilcoxon {@code p <= 0.05}), downward direction ({@code meanEffectPercent > 0}),
 *       {@code p <= 0.05}, BH {@code q <= 0.05}, and {@code meanEffectPercent >= 5.00%}.
 *       Otherwise {@code estimatedDiscountPercent} is strictly {@code 0.00}.</li>
 * </ul>
 */
public final class EmpiricalSeasonalityEstimator {

    public static final int MIN_OCCURRENCES = 3;
    public static final double ALPHA = 0.05;
    public static final BigDecimal MIN_DISCOUNT_EFFECT_PERCENT = new BigDecimal("5.00");
    public static final BigDecimal ZERO_DISCOUNT = new BigDecimal("0.00");

    public record PairedOccurrenceEffect(
            String eventKey,
            Instant startTimeUtc,
            Instant endTimeUtc,
            BigDecimal baselineMeanUsd,
            BigDecimal eventMeanUsd,
            BigDecimal percentDecrease
    ) {
    }

    public record CategoryRawEvaluation(
            String category,
            MarketRegion region,
            List<PairedOccurrenceEffect> pairedEffects,
            BigDecimal meanEffectPercent,
            Double rawPValue,
            SeasonalityImpactStatus preFdrStatus,
            String preFdrReason
    ) {
    }

    private EmpiricalSeasonalityEstimator() {
    }

    /**
     * Evaluates a single category against a region's historical events (optionally filtered to
     * a specific event series name) and region-attributed eligible observations, prior to
     * Benjamini-Hochberg FDR adjustment.
     */
    public static CategoryRawEvaluation evaluateCategoryRaw(
            String category,
            MarketRegion region,
            List<ShoppingEventEntity> events,
            List<PriceObservationEntity> rawObservations,
            Instant asOf) {
        return evaluateCategorySeriesRaw(category, null, region, events, rawObservations, asOf);
    }

    /**
     * Evaluates a single {@code (category, eventName)} series against region-attributed eligible
     * observations using equal-duration half-open windows {@code [t0 - D, t0)} and {@code [t0, t0 + D)}.
     */
    public static CategoryRawEvaluation evaluateCategorySeriesRaw(
            String category,
            String eventName,
            MarketRegion region,
            List<ShoppingEventEntity> events,
            List<PriceObservationEntity> rawObservations,
            Instant asOf) {
        if (category == null || category.isBlank()) {
            throw new IllegalArgumentException("category must not be blank");
        }
        if (region == null) {
            throw new IllegalArgumentException("region must not be null");
        }
        if (asOf == null) {
            throw new IllegalArgumentException("asOf must not be null");
        }

        List<PriceObservationEntity> eligibleObs = filterEligibleObservations(rawObservations, region, asOf);
        List<ShoppingEventEntity> candidateEvents = selectEligibleNonOverlappingEvents(events, category, eventName, region, asOf);

        List<PairedOccurrenceEffect> pairedEffects = new ArrayList<>();
        for (ShoppingEventEntity ev : candidateEvents) {
            Duration eventDuration = Duration.between(ev.getStartTimeUtc(), ev.getEndTimeUtc());
            if (eventDuration.isZero() || eventDuration.isNegative()) {
                continue;
            }
            Instant baselineStart = ev.getStartTimeUtc().minus(eventDuration);
            Instant baselineEnd = ev.getStartTimeUtc();

            BigDecimal baselineMean = computeWindowMean(eligibleObs, baselineStart, true, baselineEnd, false);
            BigDecimal eventMean = computeWindowMean(eligibleObs, ev.getStartTimeUtc(), true, ev.getEndTimeUtc(), false);

            if (baselineMean == null || eventMean == null || baselineMean.compareTo(BigDecimal.ZERO) <= 0) {
                continue; // Incomplete window excluded; never extrapolate
            }

            BigDecimal pctDecrease = baselineMean.subtract(eventMean)
                    .divide(baselineMean, 8, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(4, RoundingMode.HALF_UP);

            pairedEffects.add(new PairedOccurrenceEffect(
                    ev.getEventKey(),
                    ev.getStartTimeUtc(),
                    ev.getEndTimeUtc(),
                    baselineMean,
                    eventMean,
                    pctDecrease
            ));
        }

        int m = pairedEffects.size();
        if (m < MIN_OCCURRENCES) {
            return new CategoryRawEvaluation(
                    category, region, List.copyOf(pairedEffects), null, null,
                    SeasonalityImpactStatus.INSUFFICIENT_OCCURRENCES,
                    "Eligible paired occurrences M=" + m + " < " + MIN_OCCURRENCES);
        }

        BigDecimal sumPct = BigDecimal.ZERO;
        double[] diffs = new double[m];
        for (int i = 0; i < m; i++) {
            PairedOccurrenceEffect pe = pairedEffects.get(i);
            sumPct = sumPct.add(pe.percentDecrease());
            diffs[i] = pe.baselineMeanUsd().subtract(pe.eventMeanUsd()).doubleValue();
        }
        BigDecimal meanEffect = sumPct.divide(BigDecimal.valueOf(m), 2, RoundingMode.HALF_UP);
        double pValue = wilcoxonSignedRankTwoSidedPValue(diffs);

        if (meanEffect.compareTo(BigDecimal.ZERO) <= 0) {
            return new CategoryRawEvaluation(
                    category, region, List.copyOf(pairedEffects), meanEffect, pValue,
                    SeasonalityImpactStatus.NON_DISCOUNT_DIRECTION,
                    "Observed mean effect is non-discount (" + meanEffect + "%)");
        }
        if (pValue > ALPHA) {
            return new CategoryRawEvaluation(
                    category, region, List.copyOf(pairedEffects), meanEffect, pValue,
                    SeasonalityImpactStatus.STATISTICALLY_INSIGNIFICANT,
                    "Wilcoxon p=" + pValue + " > " + ALPHA + " (M=" + m + ")");
        }

        return new CategoryRawEvaluation(
                category, region, List.copyOf(pairedEffects), meanEffect, pValue,
                SeasonalityImpactStatus.ESTIMATED_DISCOUNT,
                "PASSED_PRE_FDR");
    }

    /**
     * Applies Benjamini-Hochberg FDR correction across all evaluated hypotheses in the family
     * and enforces q <= 0.05 and delta >= 5.0%.
     */
    public static List<SeasonalityImpactResult> applyBenjaminiHochbergAndGates(
            List<CategoryRawEvaluation> evaluations) {
        if (evaluations == null || evaluations.isEmpty()) {
            return List.of();
        }

        // Only hypotheses with M >= 3 and a computed p-value enter the multiple-testing family
        List<Integer> testableIndices = new ArrayList<>();
        for (int i = 0; i < evaluations.size(); i++) {
            if (evaluations.get(i).rawPValue() != null) {
                testableIndices.add(i);
            }
        }

        Map<Integer, Double> adjustedQByIndex = new HashMap<>();
        int mTests = testableIndices.size();
        if (mTests > 0) {
            testableIndices.sort(Comparator.comparingDouble(idx -> evaluations.get(idx).rawPValue()));
            double[] rawQ = new double[mTests];
            for (int rank = 1; rank <= mTests; rank++) {
                double p = evaluations.get(testableIndices.get(rank - 1)).rawPValue();
                rawQ[rank - 1] = Math.min(1.0, ((double) mTests / rank) * p);
            }
            // Enforce step-up monotonicity from largest rank down to 1
            for (int k = mTests - 2; k >= 0; k--) {
                rawQ[k] = Math.min(rawQ[k], rawQ[k + 1]);
            }
            for (int k = 0; k < mTests; k++) {
                adjustedQByIndex.put(testableIndices.get(k), rawQ[k]);
            }
        }

        List<SeasonalityImpactResult> results = new ArrayList<>(evaluations.size());
        for (int i = 0; i < evaluations.size(); i++) {
            CategoryRawEvaluation eval = evaluations.get(i);
            Double qValue = adjustedQByIndex.get(i);
            int count = eval.pairedEffects().size();

            if (eval.preFdrStatus() != SeasonalityImpactStatus.ESTIMATED_DISCOUNT) {
                results.add(new SeasonalityImpactResult(
                        eval.category(), eval.region(), count, eval.meanEffectPercent(),
                        ZERO_DISCOUNT, eval.rawPValue(), qValue,
                        eval.preFdrStatus(), eval.preFdrReason()));
                continue;
            }

            if (qValue == null || qValue > ALPHA) {
                results.add(new SeasonalityImpactResult(
                        eval.category(), eval.region(), count, eval.meanEffectPercent(),
                        ZERO_DISCOUNT, eval.rawPValue(), qValue,
                        SeasonalityImpactStatus.FDR_NOT_SIGNIFICANT,
                        "BH adjusted q=" + qValue + " > " + ALPHA));
                continue;
            }

            if (eval.meanEffectPercent().compareTo(MIN_DISCOUNT_EFFECT_PERCENT) < 0) {
                results.add(new SeasonalityImpactResult(
                        eval.category(), eval.region(), count, eval.meanEffectPercent(),
                        ZERO_DISCOUNT, eval.rawPValue(), qValue,
                        SeasonalityImpactStatus.EFFECT_BELOW_THRESHOLD,
                        "Mean effect " + eval.meanEffectPercent() + "% < minimum " + MIN_DISCOUNT_EFFECT_PERCENT + "%"));
                continue;
            }

            results.add(new SeasonalityImpactResult(
                    eval.category(), eval.region(), count, eval.meanEffectPercent(),
                    eval.meanEffectPercent(), eval.rawPValue(), qValue,
                    SeasonalityImpactStatus.ESTIMATED_DISCOUNT,
                    "Empirically supported discount (M=" + count + ", q=" + qValue + ")"));
        }

        return List.copyOf(results);
    }

    /**
     * Exact two-sided Wilcoxon signed-rank p-value (exact permutation for n <= 15,
     * normal approximation with continuity and tie correction for n > 15).
     */
    public static double wilcoxonSignedRankTwoSidedPValue(double[] diffs) {
        List<Double> nonZero = new ArrayList<>();
        for (double d : diffs) {
            if (Math.abs(d) > 1e-12) {
                nonZero.add(d);
            }
        }
        int n = nonZero.size();
        if (n == 0) {
            return 1.0;
        }

        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingDouble(i -> Math.abs(nonZero.get(i))));

        double[] ranks = new double[n];
        int i = 0;
        double tieCorrectionSum = 0.0;
        while (i < n) {
            int j = i + 1;
            while (j < n && Math.abs(Math.abs(nonZero.get(order[j])) - Math.abs(nonZero.get(order[i]))) < 1e-12) {
                j++;
            }
            double avgRank = (i + 1 + j) / 2.0;
            for (int k = i; k < j; k++) {
                ranks[order[k]] = avgRank;
            }
            int t = j - i;
            if (t > 1) {
                tieCorrectionSum += (double) t * (t * t - 1);
            }
            i = j;
        }

        double wPlus = 0.0;
        double wMinus = 0.0;
        for (int k = 0; k < n; k++) {
            if (nonZero.get(k) > 0) {
                wPlus += ranks[k];
            } else {
                wMinus += ranks[k];
            }
        }
        double wMinObs = Math.min(wPlus, wMinus);

        if (n <= 15) {
            int totalAssignments = 1 << n;
            int extremeCount = 0;
            double totalRankSum = n * (n + 1) / 2.0;
            for (int mask = 0; mask < totalAssignments; mask++) {
                double wp = 0.0;
                for (int bit = 0; bit < n; bit++) {
                    if ((mask & (1 << bit)) != 0) {
                        wp += ranks[bit];
                    }
                }
                double wm = totalRankSum - wp;
                if (Math.min(wp, wm) <= wMinObs + 1e-12) {
                    extremeCount++;
                }
            }
            return (double) extremeCount / totalAssignments;
        }

        double meanW = n * (n + 1) / 4.0;
        double varW = (n * (n + 1) * (2.0 * n + 1) - 0.5 * tieCorrectionSum) / 24.0;
        if (varW <= 0.0) {
            return 1.0;
        }
        double z = (Math.abs(wPlus - meanW) - 0.5) / Math.sqrt(varW);
        return Math.max(0.0, Math.min(1.0, 2.0 * (1.0 - StatisticalDiagnostics.normalCdf(z))));
    }

    private static List<PriceObservationEntity> filterEligibleObservations(
            List<PriceObservationEntity> rawObservations, MarketRegion region, Instant asOf) {
        if (rawObservations == null || rawObservations.isEmpty()) {
            return List.of();
        }
        String requiredRegion = region.name();
        return rawObservations.stream()
                .filter(o -> o != null
                        && requiredRegion.equals(o.getMarketRegion())
                        && o.getObservedAt() != null
                        && o.getCanonicalPrice() != null
                        && o.getCanonicalPrice().compareTo(BigDecimal.ZERO) >= 0
                        && !"SIMULATED".equalsIgnoreCase(o.getProvenanceType())
                        && "VERIFIED".equalsIgnoreCase(o.getVerificationStatus())
                        && !o.getObservedAt().isAfter(asOf))
                .toList();
    }

    private static List<ShoppingEventEntity> selectEligibleNonOverlappingEvents(
            List<ShoppingEventEntity> events,
            String category,
            String eventName,
            MarketRegion region,
            Instant asOf) {
        if (events == null || events.isEmpty()) {
            return List.of();
        }
        String normCat = category.trim().toLowerCase(Locale.ROOT);
        String normEventName = (eventName != null && !eventName.isBlank())
                ? eventName.trim().toLowerCase(Locale.ROOT)
                : null;

        List<ShoppingEventEntity> sorted = events.stream()
                .filter(e -> e != null
                        && e.getRegion() == region
                        && "CURATED_STATIC".equals(e.getProvenanceType())
                        && "VERIFIED".equals(e.getVerificationStatus())
                        && e.getName() != null
                        && (normEventName == null || e.getName().trim().toLowerCase(Locale.ROOT).equals(normEventName))
                        && e.getStartTimeUtc() != null
                        && e.getEndTimeUtc() != null
                        && e.getEndTimeUtc().isAfter(e.getStartTimeUtc())
                        && !e.getEndTimeUtc().isAfter(asOf)
                        && e.getTargetCategories() != null
                        && e.getTargetCategories().stream().anyMatch(c -> c != null && c.trim().toLowerCase(Locale.ROOT).equals(normCat)))
                .sorted(Comparator.comparing(ShoppingEventEntity::getStartTimeUtc)
                        .thenComparing(e -> e.getEventKey() != null ? e.getEventKey() : ""))
                .toList();

        // Deduplicate by (normalized name, region, year) and reject overlapping [t0 - D, t0 + D) windows per event series
        Set<String> seenOccurrences = new HashSet<>();
        Map<String, Instant> lastAcceptedEndBySeries = new HashMap<>();
        List<ShoppingEventEntity> selected = new ArrayList<>();

        for (ShoppingEventEntity ev : sorted) {
            String seriesKey = ev.getName().trim().toLowerCase(Locale.ROOT) + "|" + ev.getRegion();
            String dedupKey = seriesKey + "|" + ev.getOccurrenceYear();
            if (seenOccurrences.contains(dedupKey)) {
                continue;
            }
            Duration duration = Duration.between(ev.getStartTimeUtc(), ev.getEndTimeUtc());
            Instant baselineStart = ev.getStartTimeUtc().minus(duration);
            Instant lastAcceptedEnd = lastAcceptedEndBySeries.get(seriesKey);
            if (lastAcceptedEnd != null && baselineStart.isBefore(lastAcceptedEnd)) {
                continue; // Overlapping baseline/event window within the same series violates independence
            }
            seenOccurrences.add(dedupKey);
            selected.add(ev);
            lastAcceptedEndBySeries.put(seriesKey, ev.getEndTimeUtc());
        }
        return selected;
    }

    private static BigDecimal computeWindowMean(
            List<PriceObservationEntity> eligibleObs,
            Instant start, boolean startInclusive,
            Instant end, boolean endInclusive) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (PriceObservationEntity o : eligibleObs) {
            Instant t = o.getObservedAt();
            boolean afterStart = startInclusive ? !t.isBefore(start) : t.isAfter(start);
            boolean beforeEnd = endInclusive ? !t.isAfter(end) : t.isBefore(end);
            if (afterStart && beforeEnd) {
                sum = sum.add(o.getCanonicalPrice());
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return sum.divide(BigDecimal.valueOf(count), 6, RoundingMode.HALF_UP);
    }
}
