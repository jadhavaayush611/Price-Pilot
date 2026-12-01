package com.pricepilot.collection;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Offline deterministic mock feed adapter per ADR-14 Option A.
 * Generates reproducible daily UTC observations marked SIMULATED / UNVERIFIED.
 * Strictly excluded from the 'prod' profile and disabled unless pricepilot.collection.mock-enabled=true.
 */
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "pricepilot.collection.mock-enabled", havingValue = "true", matchIfMissing = false)
public class DeterministicMockFeedAdapter implements PriceCollectionAdapter {

    public static final String PROVIDER_ID = "deterministic-mock-feed";
    public static final String PROVENANCE_SIMULATED = "SIMULATED";
    public static final String VERIFICATION_UNVERIFIED = "UNVERIFIED";

    private final CollectionProperties properties;
    private final Environment environment;

    public DeterministicMockFeedAdapter(CollectionProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public String getProviderId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isAuthorizedAndHealthy() {
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        return !isProd && properties.isMockEnabled();
    }

    @Override
    public List<CollectedPriceObservation> fetchLatestObservations(CollectionQueryContext context) {
        if (context == null) {
            throw new IllegalArgumentException("CollectionQueryContext must not be null");
        }
        if (!isAuthorizedAndHealthy()) {
            throw new IllegalStateException("DeterministicMockFeedAdapter is not authorized in the active environment");
        }

        List<UUID> effectiveSellers = context.sellerIds().isEmpty()
                ? java.util.Collections.singletonList(null)
                : context.sellerIds();

        LocalDate referenceDateUtc = context.referenceTime().atZone(ZoneOffset.UTC).toLocalDate();
        List<CollectedPriceObservation> results = new ArrayList<>();

        for (UUID productId : context.productIds()) {
            for (UUID sellerId : effectiveSellers) {
                BigDecimal basePrice = deterministicBasePrice(productId, sellerId);
                for (int daysAgo = context.observationDays() - 1; daysAgo >= 0; daysAgo--) {
                    LocalDate obsDate = referenceDateUtc.minusDays(daysAgo);
                    Instant observedAt = obsDate.atStartOfDay(ZoneOffset.UTC).toInstant().truncatedTo(ChronoUnit.SECONDS);
                    if (observedAt.isAfter(context.referenceTime())) {
                        observedAt = context.referenceTime().truncatedTo(ChronoUnit.SECONDS);
                    }
                    BigDecimal dailyPrice = deterministicDailyPrice(basePrice, productId, sellerId, obsDate);

                    results.add(new CollectedPriceObservation(
                            productId,
                            sellerId,
                            PROVIDER_ID,
                            "mock://deterministic-feed/" + productId,
                            dailyPrice,
                            "USD",
                            observedAt,
                            PROVENANCE_SIMULATED,
                            VERIFICATION_UNVERIFIED
                    ));
                }
            }
        }

        return results;
    }

    private BigDecimal deterministicBasePrice(UUID productId, UUID sellerId) {
        long hash = positiveDeterministicLong(productId + "|" + (sellerId != null ? sellerId : "NONE"));
        // Deterministic base price in [50.00, 549.99]
        long cents = 5000L + (hash % 50000L);
        return BigDecimal.valueOf(cents, 2);
    }

    private BigDecimal deterministicDailyPrice(BigDecimal basePrice, UUID productId, UUID sellerId, LocalDate date) {
        long hash = positiveDeterministicLong(productId + "|" + (sellerId != null ? sellerId : "NONE") + "|" + date);
        // Bounded daily oscillation within [-5%, +5%] so synthetic series never triggers >10x anomaly
        long basisPoints = (hash % 1001L) - 500L; // [-500, +500] bps
        BigDecimal factor = BigDecimal.ONE.add(BigDecimal.valueOf(basisPoints, 4));
        return basePrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }

    private long positiveDeterministicLong(String seed) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(seed.getBytes(StandardCharsets.UTF_8));
            long value = 0;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (bytes[i] & 0xFFL);
            }
            return value & Long.MAX_VALUE;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
