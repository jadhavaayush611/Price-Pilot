package com.pricepilot.collection;

import com.pricepilot.currency.CurrencyCode;
import com.pricepilot.currency.CurrencyProperties;
import com.pricepilot.currency.CurrencyRateProvider;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Strict ingestion-boundary service for validating, normalizing to canonical USD,
 * detecting extreme (>10x) price anomalies, enforcing mock provenance/verification,
 * and computing deterministic SHA-256 idempotency keys per WU-01/WU-03 contracts.
 */
@Service
public class ObservationNormalizationService {

    public static final BigDecimal MAX_NUMERIC_10_2 = new BigDecimal("99999999.99");
    public static final BigDecimal ANOMALY_MULTIPLIER = BigDecimal.TEN;
    public static final String CANONICAL_CURRENCY = "USD";

    private static final Set<String> VALID_PROVENANCE = Set.of("LIVE", "OFFLINE_SNAPSHOT", "SIMULATED");
    private static final Set<String> VALID_VERIFICATION = Set.of("VERIFIED", "UNVERIFIED");

    private final CurrencyRateProvider currencyRateProvider;
    private final CurrencyProperties currencyProperties;
    private final PriceObservationRepository observationRepository;
    private final Clock clock;

    @Autowired
    public ObservationNormalizationService(
            CurrencyRateProvider currencyRateProvider,
            CurrencyProperties currencyProperties,
            PriceObservationRepository observationRepository) {
        this(currencyRateProvider, currencyProperties, observationRepository, Clock.systemUTC());
    }

    public ObservationNormalizationService(
            CurrencyRateProvider currencyRateProvider,
            CurrencyProperties currencyProperties,
            PriceObservationRepository observationRepository,
            Clock clock) {
        this.currencyRateProvider = currencyRateProvider;
        this.currencyProperties = currencyProperties;
        this.observationRepository = observationRepository;
        this.clock = clock;
    }

    /**
     * Validates and normalizes a raw observation.
     *
     * @param raw     the raw observation from an adapter.
     * @param isMock  true if emitted by a mock/simulated adapter; forces SIMULATED / UNVERIFIED.
     * @return validated {@link NormalizedPriceObservation}.
     * @throws ObservationValidationException if any validation or anomaly check fails.
     */
    public NormalizedPriceObservation normalizeAndValidate(CollectedPriceObservation raw, boolean isMock) {
        if (raw == null) {
            throw new ObservationValidationException("Raw observation must not be null");
        }
        if (raw.productId() == null) {
            throw new ObservationValidationException("productId must not be null");
        }

        String providerId = requireSafeToken(raw.providerId(), "providerId", 50);
        String sourceIdentifier = requireNonBlankTrimmed(raw.sourceIdentifier(), "sourceIdentifier", 100);

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        if (raw.observedAt() == null) {
            throw new ObservationValidationException("observedAt must not be null");
        }
        Instant observedAt = raw.observedAt().truncatedTo(ChronoUnit.SECONDS);
        if (observedAt.isAfter(now)) {
            throw new ObservationValidationException("Future observedAt rejected: " + observedAt);
        }

        BigDecimal rawPrice = validateRawPrice(raw.rawPrice());
        CurrencyCode rawCurrencyCode = validateSupportedCurrency(raw.rawCurrency());
        String rawCurrency = rawCurrencyCode.name();

        ConversionResult conversion = convertToCanonicalUsd(rawPrice, rawCurrencyCode, now);

        String provenanceType;
        String verificationStatus;
        if (isMock
                || DeterministicMockFeedAdapter.PROVIDER_ID.equalsIgnoreCase(providerId)
                || "SIMULATED".equalsIgnoreCase(raw.provenanceType())) {
            provenanceType = DeterministicMockFeedAdapter.PROVENANCE_SIMULATED;
            verificationStatus = DeterministicMockFeedAdapter.VERIFICATION_UNVERIFIED;
        } else {
            provenanceType = normalizeEnumToken(raw.provenanceType(), "provenanceType", VALID_PROVENANCE);
            verificationStatus = normalizeEnumToken(raw.verificationStatus(), "verificationStatus", VALID_VERIFICATION);
        }

        // Anomaly check: only compare LIVE/OFFLINE_SNAPSHOT against eligible genuine verified baselines (ADR-17).
        if (!"SIMULATED".equals(provenanceType)) {
            checkExtremePriceAnomaly(raw.productId(), raw.sellerId(), conversion.canonicalPrice());
        }

        String idempotencyKey = computeIdempotencyKey(
                providerId,
                raw.productId(),
                raw.sellerId(),
                observedAt,
                rawPrice,
                rawCurrency
        );

        return new NormalizedPriceObservation(
                UUID.randomUUID(),
                raw.productId(),
                raw.sellerId(),
                providerId,
                sourceIdentifier,
                rawPrice,
                rawCurrency,
                conversion.canonicalPrice(),
                CANONICAL_CURRENCY,
                conversion.exchangeRate(),
                conversion.exchangeRateSource(),
                conversion.exchangeRateTimestamp(),
                observedAt,
                provenanceType,
                verificationStatus,
                idempotencyKey,
                now
        );
    }

    /**
     * Computes deterministic 64-character lowercase SHA-256 idempotency key per WU-01 6-field contract:
     * {@code provider_id|product_id|seller_id|observed_at_utc|raw_price|raw_currency}.
     */
    public String computeIdempotencyKey(
            String providerId,
            UUID productId,
            UUID sellerId,
            Instant observedAtUtc,
            BigDecimal rawPrice,
            String rawCurrency) {
        String cleanProvider = requireSafeToken(providerId, "providerId", 50);
        if (productId == null) {
            throw new ObservationValidationException("productId must not be null");
        }
        String sellerToken = sellerId != null ? sellerId.toString() : "NONE";
        if (observedAtUtc == null) {
            throw new ObservationValidationException("observedAt must not be null");
        }
        String timestampToken = DateTimeFormatter.ISO_INSTANT.format(observedAtUtc.truncatedTo(ChronoUnit.SECONDS));
        BigDecimal normalizedPrice = validateRawPrice(rawPrice);
        String priceToken = normalizedPrice.toPlainString();
        String currencyToken = validateSupportedCurrency(rawCurrency).name();

        String payload = String.join("|",
                cleanProvider,
                productId.toString(),
                sellerToken,
                timestampToken,
                priceToken,
                currencyToken);

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    private void checkExtremePriceAnomaly(UUID productId, UUID sellerId, BigDecimal candidateUsd) {
        List<PriceObservationEntity> baselines =
                observationRepository.findEligibleBaselinesForProductAndSeller(productId, sellerId);
        if (baselines == null || baselines.isEmpty()) {
            return;
        }
        BigDecimal baselinePrice = baselines.get(0).getCanonicalPrice();
        if (baselinePrice == null || baselinePrice.compareTo(BigDecimal.ZERO) == 0) {
            // Zero-price baseline cannot compute a multiplicative shift; avoid division by zero.
            return;
        }
        if (candidateUsd.compareTo(baselinePrice.multiply(ANOMALY_MULTIPLIER)) > 0) {
            throw new ObservationValidationException(
                    "Extreme upward price anomaly (>10x): candidate=" + candidateUsd + ", baseline=" + baselinePrice);
        }
        if (candidateUsd.compareTo(BigDecimal.ZERO) > 0
                && baselinePrice.compareTo(candidateUsd.multiply(ANOMALY_MULTIPLIER)) > 0) {
            throw new ObservationValidationException(
                    "Extreme downward price anomaly (>10x): candidate=" + candidateUsd + ", baseline=" + baselinePrice);
        }
    }

    private BigDecimal validateRawPrice(BigDecimal rawPrice) {
        if (rawPrice == null) {
            throw new ObservationValidationException("rawPrice must not be null");
        }
        if (rawPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new ObservationValidationException("Negative rawPrice rejected: " + rawPrice);
        }
        BigDecimal stripped = rawPrice.stripTrailingZeros();
        if (stripped.scale() > 2) {
            throw new ObservationValidationException("rawPrice scale exceeds 2 decimal places: " + rawPrice);
        }
        if (rawPrice.compareTo(MAX_NUMERIC_10_2) > 0) {
            throw new ObservationValidationException("rawPrice exceeds NUMERIC(10,2) maximum: " + rawPrice);
        }
        return rawPrice.setScale(2, RoundingMode.UNNECESSARY);
    }

    private CurrencyCode validateSupportedCurrency(String rawCurrency) {
        String clean = requireSafeToken(rawCurrency, "rawCurrency", 3).toUpperCase(Locale.ROOT);
        if (!clean.matches("^[A-Z]{3}$")) {
            throw new ObservationValidationException("Invalid currency code format: " + clean);
        }
        for (CurrencyCode code : CurrencyCode.values()) {
            if (code.name().equals(clean)) {
                return code;
            }
        }
        throw new ObservationValidationException("Unsupported or unknown currency code: " + clean);
    }

    private ConversionResult convertToCanonicalUsd(BigDecimal rawPrice, CurrencyCode sourceCurrency, Instant now) {
        if (sourceCurrency == CurrencyCode.USD) {
            return new ConversionResult(
                    rawPrice.setScale(2, RoundingMode.UNNECESSARY),
                    new BigDecimal("1.000000"),
                    "IDENTITY",
                    now
            );
        }
        if (currencyProperties.getRates() == null || !currencyProperties.getRates().containsKey(sourceCurrency.name())) {
            throw new ObservationValidationException("Unverified or missing exchange rate for currency: " + sourceCurrency);
        }
        BigDecimal rate = currencyRateProvider.getExchangeRate(sourceCurrency);
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ObservationValidationException("Invalid exchange rate for currency " + sourceCurrency + ": " + rate);
        }
        BigDecimal canonicalPrice = rawPrice.divide(rate, 2, RoundingMode.HALF_UP);
        if (canonicalPrice.compareTo(MAX_NUMERIC_10_2) > 0) {
            throw new ObservationValidationException("Canonical USD price exceeds NUMERIC(10,2) maximum: " + canonicalPrice);
        }
        return new ConversionResult(
                canonicalPrice,
                rate.setScale(6, RoundingMode.HALF_UP),
                "CONFIGURED_STATIC_RATES",
                now
        );
    }

    private String requireSafeToken(String value, String fieldName, int maxLen) {
        String trimmed = requireNonBlankTrimmed(value, fieldName, maxLen);
        if (trimmed.indexOf('|') >= 0) {
            throw new ObservationValidationException(fieldName + " must not contain '|' delimiter");
        }
        return trimmed;
    }

    private String requireNonBlankTrimmed(String value, String fieldName, int maxLen) {
        if (value == null || value.isBlank()) {
            throw new ObservationValidationException(fieldName + " must not be blank");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLen) {
            throw new ObservationValidationException(fieldName + " exceeds max length " + maxLen);
        }
        return trimmed;
    }

    private String normalizeEnumToken(String value, String fieldName, Set<String> allowed) {
        String clean = requireSafeToken(value, fieldName, 30).toUpperCase(Locale.ROOT);
        if (!allowed.contains(clean)) {
            throw new ObservationValidationException("Invalid " + fieldName + ": " + clean);
        }
        return clean;
    }

    private record ConversionResult(
            BigDecimal canonicalPrice,
            BigDecimal exchangeRate,
            String exchangeRateSource,
            Instant exchangeRateTimestamp
    ) {
    }
}
