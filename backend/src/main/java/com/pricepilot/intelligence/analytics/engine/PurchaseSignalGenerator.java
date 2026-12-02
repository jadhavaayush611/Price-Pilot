package com.pricepilot.intelligence.analytics.engine;

import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.intelligence.analytics.model.*;
import com.pricepilot.seasonality.SeasonalityImpactResult;
import com.pricepilot.seasonality.SeasonalityImpactStatus;
import com.pricepilot.simulation.ExpectedSavingsStatus;
import com.pricepilot.simulation.SimulationResult;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates conservative, evidence-grounded purchase timing signals and composite
 * {@link TimingDecision}s (ADR-08 / ADR-09).
 * <p>
 * Decision Precedence in {@link #generateTimingDecision}:
 * <ol>
 *   <li>Insufficient historical stats ({@code stats == null || observationCount < 2 || dealQuality == INSUFFICIENT_DATA})
 *       → {@code INSUFFICIENT_DATA}.</li>
 *   <li>Verified real-time out-of-stock ({@code verifiedRealTime && !inStock}) → {@code CONSIDER_ALTERNATIVE}.</li>
 *   <li>{@code HIGH_PRICE} + (calibrated {@code dropProbability < 0.25} OR {@code RISING} trend OR upward exposure ≥ 10%)
 *       → {@code CONSIDER_ALTERNATIVE}. (Rising trend alone or upward exposure alone is insufficient.)</li>
 *   <li>Calibrated {@code dropProbability >= 0.60} with {@code expectedSavings > 0} (requires {@code N >= 3} &amp; Tier 1 Claim B)
 *       → {@code WAIT}.</li>
 *   <li>Verified real-time low stock ({@code verifiedRealTime && inStock && verifiedStockCount <= 3}) on favorable deal
 *       → {@code BUY_NOW}. (Missing/unverified inventory never triggers a low-stock penalty.)</li>
 *   <li>Legacy {@code EXCELLENT_DEAL && trend != FALLING} → {@code BUY_NOW}.</li>
 *   <li>Legacy {@code EXCELLENT_DEAL || GOOD_DEAL} → {@code GOOD_TIME}.</li>
 *   <li>Legacy {@code HIGH_PRICE || (ABOVE_AVERAGE && FALLING) || FALLING < -5%} → {@code WAIT}.</li>
 *   <li>{@code MONITOR}: calibrated {@code dropProbability >= 0.35}, mild {@code FALLING} trend, {@code HIGH} volatility,
 *       or valid WU-06 {@code ESTIMATED_DISCOUNT} seasonality.</li>
 *   <li>Otherwise → {@code NEUTRAL}.</li>
 * </ol>
 */
@Component
public class PurchaseSignalGenerator {

    private static final BigDecimal HIGH_DROP_PROB_THRESHOLD = new BigDecimal("0.60");
    private static final BigDecimal MODERATE_DROP_PROB_THRESHOLD = new BigDecimal("0.35");
    private static final BigDecimal LOW_DROP_PROB_THRESHOLD = new BigDecimal("0.25");
    private static final BigDecimal HIGH_EXPOSURE_RATIO = new BigDecimal("0.10");

    public enum ForecastEligibility {
        INSUFFICIENT_DATA,
        PROVISIONAL_POINT_ONLY,
        CONTINUOUS_CURVE_ELIGIBLE
    }

    public record SignalResult(PurchaseSignal signal, String reason, List<String> evidence) {}

    /**
     * Explicit verified real-time inventory evidence. Missing ({@code null}) or unverified
     * inventory never triggers a low-stock penalty.
     */
    public record InventoryEvidence(boolean verifiedRealTime, Boolean inStock, Integer verifiedStockCount) {}

    /**
     * Composite purchase timing decision exposed alongside legacy {@code purchaseSignal}.
     */
    public record TimingDecision(
            PurchaseSignal signal,
            String reason,
            List<String> evidence,
            BigDecimal dropProbability,
            BigDecimal expectedSavings,
            ExpectedSavingsStatus expectedSavingsStatus,
            BigDecimal potentialUpwardExposure,
            CalibrationStatus probabilityCalibrationStatus,
            boolean probabilityCalibrated,
            ForecastEligibility forecastEligibility,
            Integer eligibleDistinctUtcDays,
            BigDecimal appliedSeasonalDiscountPercent,
            String seasonalModifierStatus,
            boolean verifiedInventoryUsed
    ) {}

    /**
     * Reconciles WU-04 distinct eligible UTC observation date thresholds:
     * {@code N < 3 -> INSUFFICIENT_DATA}, {@code 3 <= N < 5 -> PROVISIONAL_POINT_ONLY},
     * {@code N >= 5 -> CONTINUOUS_CURVE_ELIGIBLE}.
     */
    public static ForecastEligibility classifyForecastEligibility(int eligibleDistinctUtcDays) {
        if (eligibleDistinctUtcDays < 3) {
            return ForecastEligibility.INSUFFICIENT_DATA;
        }
        if (eligibleDistinctUtcDays < 5) {
            return ForecastEligibility.PROVISIONAL_POINT_ONLY;
        }
        return ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE;
    }

    /**
     * Legacy purchase signal generator (preserved for existing callers and tests).
     */
    public SignalResult generateSignal(
            PriceStatistics stats,
            PriceTrend trend,
            Double trendPercentage,
            PriceVolatility volatility,
            Double volatilityValue,
            DealQuality dealQuality,
            Double positionScore) {

        if (stats == null || stats.getObservationCount() < 2 || dealQuality == DealQuality.INSUFFICIENT_DATA) {
            return new SignalResult(
                    PurchaseSignal.INSUFFICIENT_DATA,
                    "Insufficient historical price records to determine a purchase timing signal.",
                    Collections.emptyList()
            );
        }

        BigDecimal current = stats.getCurrentPrice();
        BigDecimal min = stats.getHistoricalMin();
        BigDecimal avg = stats.getHistoricalAvg();
        BigDecimal max = stats.getHistoricalMax();

        PurchaseSignal signal;
        String reason;

        if (dealQuality == DealQuality.EXCELLENT_DEAL && trend != PriceTrend.FALLING) {
            signal = PurchaseSignal.BUY_NOW;
            reason = String.format("Current price ($%s) is at or near the all-time historical low ($%s) and significantly below the historical average ($%s).", current, min, avg);
        } else if (dealQuality == DealQuality.EXCELLENT_DEAL || dealQuality == DealQuality.GOOD_DEAL) {
            signal = PurchaseSignal.GOOD_TIME;
            reason = String.format("Current price ($%s) is favorably positioned below the historical average ($%s), offering strong comparative value.", current, avg);
        } else if (dealQuality == DealQuality.HIGH_PRICE || (dealQuality == DealQuality.ABOVE_AVERAGE && trend == PriceTrend.FALLING)) {
            signal = PurchaseSignal.WAIT;
            reason = String.format("Current price ($%s) is elevated near the historical high ($%s); waiting may yield better value.", current, max);
        } else if (trend == PriceTrend.FALLING && trendPercentage != null && trendPercentage < -5.0) {
            signal = PurchaseSignal.WAIT;
            reason = String.format("Active downward price trend (%s%%) suggests potential further reductions; waiting is reasonable.", trendPercentage);
        } else {
            signal = PurchaseSignal.NEUTRAL;
            reason = String.format("Current price ($%s) is aligned with typical historical market averages ($%s).", current, avg);
        }

        List<String> evidence = buildEvidence(stats, trend, trendPercentage, volatility, volatilityValue);

        return new SignalResult(signal, reason, Collections.unmodifiableList(evidence));
    }

    public TimingDecision generateTimingDecision(
            PriceStatistics stats,
            PriceTrend trend,
            Double trendPercentage,
            PriceVolatility volatility,
            Double volatilityValue,
            DealQuality dealQuality,
            Double positionScore,
            SimulationResult simulation,
            InventoryEvidence inventory,
            SeasonalityImpactResult seasonality) {
        Integer inferredDays = simulation != null && simulation.calibrationSampleCount() >= 30 ? simulation.calibrationSampleCount() : null;
        ForecastEligibility inferredEligibility = simulation != null
                ? ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE
                : ForecastEligibility.INSUFFICIENT_DATA;
        return generateTimingDecision(
                stats, trend, trendPercentage, volatility, volatilityValue, dealQuality, positionScore,
                inferredEligibility, inferredDays, simulation, inventory, seasonality);
    }

    /**
     * Generates the expanded {@link TimingDecision} integrating historical statistics,
     * WU-04 forecast eligibility ({@code N} distinct eligible UTC dates), calibrated {@link SimulationResult},
     * optional verified real-time {@link InventoryEvidence}, and optional WU-06 {@link SeasonalityImpactResult}.
     */
    public TimingDecision generateTimingDecision(
            PriceStatistics stats,
            PriceTrend trend,
            Double trendPercentage,
            PriceVolatility volatility,
            Double volatilityValue,
            DealQuality dealQuality,
            Double positionScore,
            ForecastEligibility forecastEligibility,
            Integer eligibleDistinctUtcDays,
            SimulationResult simulation,
            InventoryEvidence inventory,
            SeasonalityImpactResult seasonality) {

        ForecastEligibility resolvedEligibility = forecastEligibility != null
                ? forecastEligibility
                : (eligibleDistinctUtcDays != null
                ? classifyForecastEligibility(eligibleDistinctUtcDays)
                : ForecastEligibility.INSUFFICIENT_DATA);

        boolean forecastEvidenceAllowed = resolvedEligibility != ForecastEligibility.INSUFFICIENT_DATA;

        boolean probCalibrated = forecastEvidenceAllowed
                && simulation != null
                && simulation.probabilityCalibrationStatus() == CalibrationStatus.CALIBRATED
                && simulation.dropProbability() != null;

        BigDecimal dropProb = probCalibrated ? simulation.dropProbability() : null;
        BigDecimal expectedSavings = (forecastEvidenceAllowed && simulation != null) ? simulation.expectedSavings() : null;
        ExpectedSavingsStatus savingsStatus = (forecastEvidenceAllowed && simulation != null && simulation.expectedSavingsStatus() != null)
                ? simulation.expectedSavingsStatus()
                : ExpectedSavingsStatus.SUPPRESSED;
        BigDecimal upwardExposure = (forecastEvidenceAllowed && simulation != null) ? simulation.potentialUpwardExposure() : null;
        CalibrationStatus probStatus = simulation != null && simulation.probabilityCalibrationStatus() != null
                ? simulation.probabilityCalibrationStatus()
                : CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA;

        boolean validSeasonality = seasonality != null
                && seasonality.status() == SeasonalityImpactStatus.ESTIMATED_DISCOUNT
                && seasonality.estimatedDiscountPercent() != null
                && seasonality.estimatedDiscountPercent().compareTo(BigDecimal.ZERO) > 0;
        BigDecimal seasonalDiscount = validSeasonality ? seasonality.estimatedDiscountPercent() : null;
        String seasonalStatus = seasonality != null && seasonality.status() != null
                ? seasonality.status().name()
                : "ABSENT";

        boolean verifiedInventory = inventory != null && inventory.verifiedRealTime();

        if (stats == null || stats.getObservationCount() < 2 || dealQuality == DealQuality.INSUFFICIENT_DATA) {
            return new TimingDecision(
                    PurchaseSignal.INSUFFICIENT_DATA,
                    "Insufficient historical price records to determine a purchase timing decision.",
                    Collections.emptyList(),
                    dropProb, expectedSavings, savingsStatus, upwardExposure,
                    probStatus, probCalibrated,
                    resolvedEligibility, eligibleDistinctUtcDays,
                    seasonalDiscount, seasonalStatus,
                    verifiedInventory
            );
        }

        List<String> evidence = new ArrayList<>(buildEvidence(stats, trend, trendPercentage, volatility, volatilityValue));

        if (!forecastEvidenceAllowed) {
            evidence.add("Forecast-based timing suppressed: insufficient eligible distinct UTC observation dates (N < 3)");
        } else if (probCalibrated) {
            evidence.add(String.format("Calibrated %d-day drop probability: %s (expected savings: $%s)",
                    simulation.horizonDays(), dropProb, expectedSavings));
        } else if (simulation != null) {
            evidence.add("Calibrated drop probability suppressed (" + probStatus + ")");
        }
        if (upwardExposure != null) {
            evidence.add(String.format("Potential 95%% upward price exposure: $%s", upwardExposure));
        }
        if (validSeasonality) {
            evidence.add(String.format("Empirical seasonal discount evidence (%s %s): %s%%",
                    seasonality.region(), seasonality.category(), seasonalDiscount));
        }

        if (verifiedInventory && Boolean.FALSE.equals(inventory.inStock())) {
            evidence.add("Verified real-time inventory reports item out of stock");
            return new TimingDecision(
                    PurchaseSignal.CONSIDER_ALTERNATIVE,
                    "Verified real-time inventory indicates this item is out of stock; consider alternatives.",
                    Collections.unmodifiableList(evidence),
                    dropProb, expectedSavings, savingsStatus, upwardExposure,
                    probStatus, probCalibrated,
                    resolvedEligibility, eligibleDistinctUtcDays,
                    seasonalDiscount, seasonalStatus,
                    true
            );
        }

        BigDecimal current = stats.getCurrentPrice();
        BigDecimal min = stats.getHistoricalMin();
        BigDecimal avg = stats.getHistoricalAvg();
        BigDecimal max = stats.getHistoricalMax();

        boolean verifiedLowStock = verifiedInventory
                && Boolean.TRUE.equals(inventory.inStock())
                && inventory.verifiedStockCount() != null
                && inventory.verifiedStockCount() <= 3;
        if (verifiedLowStock) {
            evidence.add(String.format("Verified real-time inventory is low (%d units remaining)", inventory.verifiedStockCount()));
        }

        boolean highUpwardExposure = upwardExposure != null
                && current != null
                && current.compareTo(BigDecimal.ZERO) > 0
                && upwardExposure.divide(current, 4, RoundingMode.HALF_UP).compareTo(HIGH_EXPOSURE_RATIO) >= 0;

        PurchaseSignal signal;
        String reason;

        if (dealQuality == DealQuality.HIGH_PRICE
                && ((probCalibrated && dropProb.compareTo(LOW_DROP_PROB_THRESHOLD) < 0)
                || trend == PriceTrend.RISING
                || highUpwardExposure)) {
            signal = PurchaseSignal.CONSIDER_ALTERNATIVE;
            reason = String.format("Current price ($%s) is elevated near historical high ($%s) with unfavorable downward prospects; consider alternatives.", current, max);
        } else if (probCalibrated
                && dropProb.compareTo(HIGH_DROP_PROB_THRESHOLD) >= 0
                && expectedSavings != null
                && expectedSavings.compareTo(BigDecimal.ZERO) > 0) {
            signal = PurchaseSignal.WAIT;
            reason = String.format("Calibrated simulation indicates a %s%% drop probability with $%s expected savings; waiting is advised.",
                    dropProb.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP), expectedSavings);
        } else if (verifiedLowStock && (dealQuality == DealQuality.EXCELLENT_DEAL || dealQuality == DealQuality.GOOD_DEAL)) {
            signal = PurchaseSignal.BUY_NOW;
            reason = String.format("Favorable price ($%s) combined with verified low real-time inventory (%d left) supports buying now.",
                    current, inventory.verifiedStockCount());
        } else if (dealQuality == DealQuality.EXCELLENT_DEAL && trend != PriceTrend.FALLING) {
            signal = PurchaseSignal.BUY_NOW;
            reason = String.format("Current price ($%s) is at or near the all-time historical low ($%s) and significantly below the historical average ($%s).", current, min, avg);
        } else if (dealQuality == DealQuality.EXCELLENT_DEAL || dealQuality == DealQuality.GOOD_DEAL) {
            signal = PurchaseSignal.GOOD_TIME;
            reason = String.format("Current price ($%s) is favorably positioned below the historical average ($%s), offering strong comparative value.", current, avg);
        } else if (dealQuality == DealQuality.HIGH_PRICE
                || (dealQuality == DealQuality.ABOVE_AVERAGE && trend == PriceTrend.FALLING)
                || (trend == PriceTrend.FALLING && trendPercentage != null && trendPercentage < -5.0)) {
            signal = PurchaseSignal.WAIT;
            reason = String.format("Current price ($%s) is elevated or actively falling; waiting may yield better value.", current);
        } else if ((probCalibrated && dropProb.compareTo(MODERATE_DROP_PROB_THRESHOLD) >= 0)
                || trend == PriceTrend.FALLING
                || volatility == PriceVolatility.HIGH
                || validSeasonality) {
            signal = PurchaseSignal.MONITOR;
            reason = String.format("Current price ($%s) is near typical averages ($%s) with active price movement or seasonal/drop signals worth monitoring.", current, avg);
        } else {
            signal = PurchaseSignal.NEUTRAL;
            reason = String.format("Current price ($%s) is aligned with typical historical market averages ($%s).", current, avg);
        }

        return new TimingDecision(
                signal, reason, Collections.unmodifiableList(evidence),
                dropProb, expectedSavings, savingsStatus, upwardExposure,
                probStatus, probCalibrated,
                resolvedEligibility, eligibleDistinctUtcDays,
                seasonalDiscount, seasonalStatus,
                verifiedInventory
        );
    }

    private List<String> buildEvidence(
            PriceStatistics stats,
            PriceTrend trend,
            Double trendPercentage,
            PriceVolatility volatility,
            Double volatilityValue) {

        List<String> evidence = new ArrayList<>();
        BigDecimal current = stats.getCurrentPrice();
        BigDecimal min = stats.getHistoricalMin();
        BigDecimal avg = stats.getHistoricalAvg();

        if (min != null && min.compareTo(BigDecimal.ZERO) > 0) {
            double lowDiffPercent = ((current.doubleValue() - min.doubleValue()) / min.doubleValue()) * 100.0;
            double roundedDiff = BigDecimal.valueOf(lowDiffPercent).setScale(1, RoundingMode.HALF_UP).doubleValue();
            if (roundedDiff <= 1.0) {
                evidence.add(String.format("Current price is at the recorded all-time low ($%s)", min));
            } else {
                evidence.add(String.format("Current price is %s%% above the recorded all-time low ($%s)", roundedDiff, min));
            }
        }

        if (avg != null && avg.compareTo(BigDecimal.ZERO) > 0) {
            double avgDiffPercent = ((current.doubleValue() - avg.doubleValue()) / avg.doubleValue()) * 100.0;
            double roundedAvgDiff = BigDecimal.valueOf(Math.abs(avgDiffPercent)).setScale(1, RoundingMode.HALF_UP).doubleValue();
            if (avgDiffPercent < 0) {
                evidence.add(String.format("Current price is %s%% below the historical average ($%s)", roundedAvgDiff, avg));
            } else if (avgDiffPercent > 0) {
                evidence.add(String.format("Current price is %s%% above the historical average ($%s)", roundedAvgDiff, avg));
            } else {
                evidence.add(String.format("Current price matches the historical average ($%s)", avg));
            }
        }

        if (volatility != null && volatility != PriceVolatility.INSUFFICIENT_DATA && volatilityValue != null) {
            double pct = BigDecimal.valueOf(volatilityValue * 100.0).setScale(1, RoundingMode.HALF_UP).doubleValue();
            String stabilityDesc = switch (volatility) {
                case LOW -> "high price consistency";
                case MEDIUM -> "moderate price fluctuations";
                case HIGH -> "frequent, volatile price swings";
                default -> "variable pricing";
            };
            evidence.add(String.format("Price volatility is %s (CV: %s%%), indicating %s", volatility.name(), pct, stabilityDesc));
        }

        if (trend != null && trend != PriceTrend.INSUFFICIENT_DATA && trendPercentage != null) {
            evidence.add(String.format("Recent trajectory reflects a %s trend (%s%s%% relative to baseline)",
                    trend.name(), trendPercentage >= 0 ? "+" : "", trendPercentage));
        }

        return evidence;
    }
}
