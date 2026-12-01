package com.pricepilot.forecast;

import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seller.SellerRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic, side-effect-free interim forecasting service implementing
 * {@code WINDOWED_BASELINE_PERCENTAGE} over ADR-17 eligible {@code price_observations}.
 * <p>
 * Computes a historical trend estimate ({@code TREND_ESTIMATE}) using a 60/40 chronological
 * split in {@link BigDecimal} arithmetic. Predictive price, confidence, uncertainty, and
 * reliability fields remain {@code null} until WU-05/WU-07 calibration gates pass.
 */
@Service
public class WindowedBaselinePercentageForecastingService implements ForecastingService {

    public static final int MIN_ELIGIBLE_OBSERVATIONS = 3;
    public static final int DEFAULT_HORIZON_DAYS = 7;
    public static final long DISCONTINUITY_GAP_DAYS = 14L;
    public static final long FRESHNESS_MAX_HOURS = 168L;

    private static final Set<Integer> ALLOWED_HORIZONS = Set.of(7, 14, 30);
    private static final int INTERMEDIATE_SCALE = 8;
    private static final int PERCENTAGE_SCALE = 2;

    private final PriceObservationRepository observationRepository;
    private final ProductRepository productRepository;
    private final SellerRepository sellerRepository;
    private final Clock clock;

    @Autowired
    public WindowedBaselinePercentageForecastingService(
            PriceObservationRepository observationRepository,
            ProductRepository productRepository,
            SellerRepository sellerRepository) {
        this(observationRepository, productRepository, sellerRepository, Clock.systemUTC());
    }

    public WindowedBaselinePercentageForecastingService(
            PriceObservationRepository observationRepository,
            ProductRepository productRepository,
            SellerRepository sellerRepository,
            Clock clock) {
        this.observationRepository = observationRepository;
        this.productRepository = productRepository;
        this.sellerRepository = sellerRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ForecastResult generateForecast(UUID productId, UUID sellerId, Integer horizonDays) {
        if (productId == null) {
            throw new IllegalArgumentException("productId must not be null");
        }
        int resolvedHorizon = resolveHorizonDays(horizonDays);

        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        if (sellerId != null && !sellerRepository.existsById(sellerId)) {
            throw new ResourceNotFoundException("Seller not found: " + sellerId);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);

        List<PriceObservationEntity> eligibleSeries = sellerId == null
                ? observationRepository.findEligibleObservationsForProduct(productId)
                : observationRepository.findEligibleObservationsForProductAndSeller(productId, sellerId);

        validateSeriesIntegrity(eligibleSeries, now);

        int count = eligibleSeries.size();
        boolean discontinuous = detectDiscontinuity(eligibleSeries);
        String freshnessStatus = count == 0
                ? null
                : computeFreshnessStatus(eligibleSeries.get(count - 1).getObservedAt(), now);

        if (count < MIN_ELIGIBLE_OBSERVATIONS) {
            return insufficientDataResult(
                    productId, sellerId, resolvedHorizon, count,
                    freshnessStatus, discontinuous, "INSUFFICIENT_ELIGIBLE_OBSERVATIONS", now);
        }

        int splitIndex = computeBaselineSplitIndex(count);
        List<PriceObservationEntity> baselineWindow = eligibleSeries.subList(0, splitIndex);
        List<PriceObservationEntity> recentWindow = eligibleSeries.subList(splitIndex, count);

        BigDecimal baselineAvg = computeAverage(baselineWindow);
        if (baselineAvg.compareTo(BigDecimal.ZERO) <= 0) {
            return insufficientDataResult(
                    productId, sellerId, resolvedHorizon, count,
                    freshnessStatus, discontinuous, "NON_POSITIVE_BASELINE", now);
        }

        BigDecimal recentAvg = computeAverage(recentWindow);
        BigDecimal percentageChange = recentAvg.subtract(baselineAvg)
                .divide(baselineAvg, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(PERCENTAGE_SCALE, RoundingMode.HALF_UP);

        String reason = "STALE".equals(freshnessStatus)
                ? "STALE_HISTORICAL_TREND_ONLY"
                : "HISTORICAL_TREND_ONLY";

        return new ForecastResult(
                productId,
                sellerId,
                resolvedHorizon,
                count,
                ForecastStatus.TREND_ESTIMATE,
                ForecastMethod.WINDOWED_BASELINE_PERCENTAGE,
                percentageChange,
                null,
                null,
                null,
                null,
                freshnessStatus,
                discontinuous,
                reason,
                now
        );
    }

    public static int computeBaselineSplitIndex(int totalCount) {
        if (totalCount < MIN_ELIGIBLE_OBSERVATIONS) {
            throw new IllegalArgumentException("totalCount must be >= " + MIN_ELIGIBLE_OBSERVATIONS);
        }
        int split = Math.max(1, (int) Math.round(totalCount * 0.60));
        return Math.min(split, totalCount - 1);
    }

    public static boolean detectDiscontinuity(List<PriceObservationEntity> chronologicalSeries) {
        if (chronologicalSeries == null || chronologicalSeries.size() < 2) {
            return false;
        }
        for (int i = 1; i < chronologicalSeries.size(); i++) {
            LocalDate prevDate = chronologicalSeries.get(i - 1).getObservedAt().atZone(ZoneOffset.UTC).toLocalDate();
            LocalDate currDate = chronologicalSeries.get(i).getObservedAt().atZone(ZoneOffset.UTC).toLocalDate();
            if (ChronoUnit.DAYS.between(prevDate, currDate) > DISCONTINUITY_GAP_DAYS) {
                return true;
            }
        }
        return false;
    }

    public static String computeFreshnessStatus(Instant latestObservedAt, Instant asOf) {
        if (latestObservedAt == null || asOf == null) {
            return "STALE";
        }
        long ageHours = Duration.between(latestObservedAt, asOf).toHours();
        return ageHours <= FRESHNESS_MAX_HOURS ? "FRESH" : "STALE";
    }

    private int resolveHorizonDays(Integer horizonDays) {
        int resolved = horizonDays == null ? DEFAULT_HORIZON_DAYS : horizonDays;
        if (!ALLOWED_HORIZONS.contains(resolved)) {
            throw new IllegalArgumentException("horizonDays must be one of 7, 14, or 30, but was: " + resolved);
        }
        return resolved;
    }

    private void validateSeriesIntegrity(List<PriceObservationEntity> series, Instant now) {
        for (PriceObservationEntity obs : series) {
            if (obs.getObservedAt() == null) {
                throw new IllegalArgumentException("Eligible observation missing observedAt");
            }
            if (obs.getObservedAt().truncatedTo(ChronoUnit.SECONDS).isAfter(now)) {
                throw new IllegalArgumentException("Future observation timestamp rejected: " + obs.getObservedAt());
            }
            if (obs.getCanonicalPrice() == null || obs.getCanonicalPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Invalid negative or null canonicalPrice on observation: " + obs.getId());
            }
        }
    }

    private BigDecimal computeAverage(List<PriceObservationEntity> window) {
        BigDecimal sum = BigDecimal.ZERO;
        for (PriceObservationEntity obs : window) {
            sum = sum.add(obs.getCanonicalPrice());
        }
        return sum.divide(BigDecimal.valueOf(window.size()), INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    }

    private ForecastResult insufficientDataResult(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            long count,
            String freshnessStatus,
            boolean discontinuous,
            String reason,
            Instant generatedAt) {
        return new ForecastResult(
                productId,
                sellerId,
                horizonDays,
                count,
                ForecastStatus.INSUFFICIENT_DATA,
                ForecastMethod.WINDOWED_BASELINE_PERCENTAGE,
                null,
                null,
                null,
                null,
                null,
                freshnessStatus,
                discontinuous,
                reason,
                generatedAt
        );
    }
}
