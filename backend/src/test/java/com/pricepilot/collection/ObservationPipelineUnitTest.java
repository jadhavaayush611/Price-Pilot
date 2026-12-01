package com.pricepilot.collection;

import com.pricepilot.currency.ConfiguredCurrencyRateProvider;
import com.pricepilot.currency.CurrencyCode;
import com.pricepilot.currency.CurrencyProperties;
import com.pricepilot.currency.CurrencyRateProvider;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ObservationPipelineUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-01T12:00:00Z");

    private CurrencyProperties currencyProperties;
    private CurrencyRateProvider rateProvider;
    private PriceObservationRepository observationRepository;
    private ObservationNormalizationService normalizationService;
    private DeterministicMockFeedAdapter mockAdapter;

    @BeforeEach
    void setUp() {
        currencyProperties = new CurrencyProperties();
        rateProvider = new ConfiguredCurrencyRateProvider(currencyProperties);
        observationRepository = mock(PriceObservationRepository.class);
        when(observationRepository.findEligibleBaselinesForProductAndSeller(any(), any())).thenReturn(List.of());

        normalizationService = new ObservationNormalizationService(
                rateProvider,
                currencyProperties,
                observationRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        CollectionProperties props = new CollectionProperties();
        props.setEnabled(true);
        props.setMockEnabled(true);
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        mockAdapter = new DeterministicMockFeedAdapter(props, env);
    }

    @Test
    @DisplayName("1-3. Deterministic mock output, stable daily UTC timestamps, and product/seller association")
    void deterministicMockOutputAcrossRepeatedRuns() {
        UUID prodId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID sellerId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        CollectionQueryContext ctx = new CollectionQueryContext(List.of(prodId), List.of(sellerId), FIXED_NOW, 3);

        List<CollectedPriceObservation> run1 = mockAdapter.fetchLatestObservations(ctx);
        List<CollectedPriceObservation> run2 = mockAdapter.fetchLatestObservations(ctx);

        assertEquals(3, run1.size());
        assertEquals(run1, run2);
        assertEquals(Instant.parse("2026-11-29T00:00:00Z"), run1.get(0).observedAt());
        assertEquals(Instant.parse("2026-11-30T00:00:00Z"), run1.get(1).observedAt());
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), run1.get(2).observedAt());
        assertTrue(run1.stream().allMatch(o -> prodId.equals(o.productId()) && sellerId.equals(o.sellerId())));
    }

    @Test
    @DisplayName("4. Negative price is rejected")
    void negativePriceRejected() {
        CollectedPriceObservation raw = liveObservation(new BigDecimal("-1.00"), "USD", FIXED_NOW.minusSeconds(60));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(raw, false));
    }

    @Test
    @DisplayName("5. Invalid decimal scale or magnitude is rejected")
    void invalidDecimalRejected() {
        CollectedPriceObservation badScale = liveObservation(new BigDecimal("10.123"), "USD", FIXED_NOW.minusSeconds(60));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(badScale, false));

        CollectedPriceObservation tooLarge = liveObservation(new BigDecimal("100000000.00"), "USD", FIXED_NOW.minusSeconds(60));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(tooLarge, false));
    }

    @Test
    @DisplayName("6. Future timestamp is rejected")
    void futureTimestampRejected() {
        CollectedPriceObservation future = liveObservation(new BigDecimal("99.99"), "USD", FIXED_NOW.plusSeconds(10));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(future, false));
    }

    @Test
    @DisplayName("7. Greater-than-10x anomaly is rejected against verified genuine baseline")
    void greaterThanTenXAnomalyRejected() {
        UUID prodId = UUID.randomUUID();
        PriceObservationEntity baseline = PriceObservationEntity.builder()
                .canonicalPrice(new BigDecimal("100.00"))
                .provenanceType("LIVE")
                .verificationStatus("VERIFIED")
                .build();
        when(observationRepository.findEligibleBaselinesForProductAndSeller(prodId, null))
                .thenReturn(List.of(baseline));

        CollectedPriceObservation spike = new CollectedPriceObservation(
                prodId, null, "test-provider", "src-1",
                new BigDecimal("1000.01"), "USD", FIXED_NOW.minusSeconds(60), "LIVE", "VERIFIED"
        );
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(spike, false));

        // Exactly 10x (1000.00) is allowed; >10x is rejected
        CollectedPriceObservation boundary = new CollectedPriceObservation(
                prodId, null, "test-provider", "src-1",
                new BigDecimal("1000.00"), "USD", FIXED_NOW.minusSeconds(60), "LIVE", "VERIFIED"
        );
        assertDoesNotThrow(() -> normalizationService.normalizeAndValidate(boundary, false));
    }

    @Test
    @DisplayName("8. Zero-price baseline avoids division by zero")
    void zeroBaselineHandledSafely() {
        UUID prodId = UUID.randomUUID();
        PriceObservationEntity zeroBaseline = PriceObservationEntity.builder()
                .canonicalPrice(BigDecimal.ZERO)
                .provenanceType("LIVE")
                .verificationStatus("VERIFIED")
                .build();
        when(observationRepository.findEligibleBaselinesForProductAndSeller(prodId, null))
                .thenReturn(List.of(zeroBaseline));

        CollectedPriceObservation obs = new CollectedPriceObservation(
                prodId, null, "test-provider", "src-1",
                new BigDecimal("50.00"), "USD", FIXED_NOW.minusSeconds(60), "LIVE", "VERIFIED"
        );
        NormalizedPriceObservation normalized = normalizationService.normalizeAndValidate(obs, false);
        assertEquals(new BigDecimal("50.00"), normalized.canonicalPrice());
    }

    @Test
    @DisplayName("9. Unknown currency code is rejected without silent INR fallback")
    void unknownCurrencyRejected() {
        CollectedPriceObservation unknown = liveObservation(new BigDecimal("100.00"), "XYZ", FIXED_NOW.minusSeconds(60));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(unknown, false));
    }

    @Test
    @DisplayName("10. Missing or non-positive conversion rate is rejected")
    void missingOrUnverifiedConversionRejected() {
        currencyProperties.getRates().remove(CurrencyCode.EUR.name());
        CollectedPriceObservation eurMissing = liveObservation(new BigDecimal("90.00"), "EUR", FIXED_NOW.minusSeconds(60));
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(eurMissing, false));

        currencyProperties.getRates().put(CurrencyCode.EUR.name(), BigDecimal.ZERO);
        assertThrows(ObservationValidationException.class, () -> normalizationService.normalizeAndValidate(eurMissing, false));
    }

    @Test
    @DisplayName("11. Canonical USD normalization preserves raw amount/currency and converts accurately")
    void canonicalUsdNormalization() {
        CollectedPriceObservation inr = liveObservation(new BigDecimal("8000.00"), "INR", FIXED_NOW.minus(1, ChronoUnit.HOURS));
        NormalizedPriceObservation normalized = normalizationService.normalizeAndValidate(inr, false);

        assertEquals(new BigDecimal("8000.00"), normalized.rawPrice());
        assertEquals("INR", normalized.rawCurrency());
        assertEquals(new BigDecimal("100.00"), normalized.canonicalPrice());
        assertEquals("USD", normalized.canonicalCurrency());
        assertEquals(new BigDecimal("80.000000"), normalized.exchangeRate());
    }

    @Test
    @DisplayName("12-13. Mock provenance (SIMULATED) and verification (UNVERIFIED) are strictly enforced")
    void mockProvenanceAndVerificationEnforced() {
        // Even if raw DTO attempts to spoof LIVE / VERIFIED, isMock=true or mock provider forces SIMULATED / UNVERIFIED
        CollectedPriceObservation spoofed = new CollectedPriceObservation(
                UUID.randomUUID(), null, DeterministicMockFeedAdapter.PROVIDER_ID, "mock://x",
                new BigDecimal("120.00"), "USD", FIXED_NOW.minusSeconds(60), "LIVE", "VERIFIED"
        );
        NormalizedPriceObservation normalized = normalizationService.normalizeAndValidate(spoofed, true);

        assertEquals("SIMULATED", normalized.provenanceType());
        assertEquals("UNVERIFIED", normalized.verificationStatus());
    }

    @Test
    @DisplayName("14. Deterministic SHA-256 idempotency key follows 6-field WU-01 contract")
    void deterministicIdempotencyKeyGeneration() {
        UUID prodId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        String k1 = normalizationService.computeIdempotencyKey(
                "deterministic-mock-feed", prodId, null, FIXED_NOW, new BigDecimal("99.9"), "usd");
        String k2 = normalizationService.computeIdempotencyKey(
                " deterministic-mock-feed ", prodId, null, FIXED_NOW, new BigDecimal("99.90"), "USD");

        assertEquals(k1, k2);
        assertThat(k1).matches("^[0-9a-f]{64}$");
    }

    private CollectedPriceObservation liveObservation(BigDecimal price, String currency, Instant observedAt) {
        return new CollectedPriceObservation(
                UUID.randomUUID(),
                null,
                "test-provider",
                "src-1",
                price,
                currency,
                observedAt,
                "LIVE",
                "VERIFIED"
        );
    }
}
