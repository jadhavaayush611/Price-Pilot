package com.pricepilot.forecast;

import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seller.SellerEntity;
import com.pricepilot.seller.SellerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ForecastingServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-01T12:00:00Z");

    private PriceObservationRepository observationRepository;
    private ProductRepository productRepository;
    private SellerRepository sellerRepository;
    private WindowedBaselinePercentageForecastingService service;

    private UUID productId;
    private UUID sellerId;

    @BeforeEach
    void setUp() {
        observationRepository = mock(PriceObservationRepository.class);
        productRepository = mock(ProductRepository.class);
        sellerRepository = mock(SellerRepository.class);
        service = new WindowedBaselinePercentageForecastingService(
                observationRepository,
                productRepository,
                sellerRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        productId = UUID.randomUUID();
        sellerId = UUID.randomUUID();
        when(productRepository.existsById(productId)).thenReturn(true);
        when(sellerRepository.existsById(sellerId)).thenReturn(true);
    }

    @Test
    @DisplayName("1-3, 19. N=0, N=1, N=2 return INSUFFICIENT_DATA with explicit null metrics")
    void insufficientDataForFewerThanThreeObservations() {
        // N = 0
        when(observationRepository.findEligibleObservationsForProduct(productId)).thenReturn(List.of());
        ForecastResult r0 = service.generateForecast(productId, null, null);
        assertInsufficient(r0, 0, null, false);
        assertEquals(7, r0.horizonDays());
        assertEquals(FIXED_NOW, r0.generatedAt());

        // N = 1
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(obs("100.00", FIXED_NOW.minus(2, ChronoUnit.HOURS))));
        ForecastResult r1 = service.generateForecast(productId, null, 14);
        assertInsufficient(r1, 1, "FRESH", false);
        assertEquals(14, r1.horizonDays());

        // N = 2
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", FIXED_NOW.minus(20, ChronoUnit.DAYS)),
                        obs("110.00", FIXED_NOW.minus(2, ChronoUnit.HOURS))
                ));
        ForecastResult r2 = service.generateForecast(productId, null, 30);
        assertInsufficient(r2, 2, "FRESH", true);
        assertEquals(30, r2.horizonDays());
    }

    @Test
    @DisplayName("4-5. N=3 deterministic calculation produces TREND_ESTIMATE with null predictive/confidence fields")
    void deterministicCalculationAtMinimumSampleSize() {
        // N = 3 -> split = round(1.8) = 2 -> baseline=[100, 100] (avg 100), recent=[115] (avg 115) -> +15.00%
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", FIXED_NOW.minus(3, ChronoUnit.DAYS)),
                        obs("100.00", FIXED_NOW.minus(2, ChronoUnit.DAYS)),
                        obs("115.00", FIXED_NOW.minus(1, ChronoUnit.DAYS))
                ));

        ForecastResult r1 = service.generateForecast(productId, null, 7);
        ForecastResult r2 = service.generateForecast(productId, null, 7);

        assertEquals(r1, r2);
        assertEquals(ForecastStatus.TREND_ESTIMATE, r1.status());
        assertEquals(ForecastMethod.WINDOWED_BASELINE_PERCENTAGE, r1.method());
        assertEquals(3, r1.eligibleObservationCount());
        assertEquals(0, new BigDecimal("15.00").compareTo(r1.percentageChange()));
        assertNull(r1.predictedPrice());
        assertNull(r1.buyConfidenceScore());
        assertNull(r1.uncertaintyInterval());
        assertNull(r1.reliabilityScore());
        assertEquals("FRESH", r1.freshnessStatus());
        assertFalse(r1.seriesDiscontinuous());
    }

    @Test
    @DisplayName("6. Exact 60/40 split and rounding behavior for N=3..10")
    void exact6040SplitForN3ThroughN10() {
        int[] expectedSplits = {2, 2, 3, 4, 4, 5, 5, 6}; // N = 3,4,5,6,7,8,9,10
        for (int n = 3; n <= 10; n++) {
            assertEquals(expectedSplits[n - 3],
                    WindowedBaselinePercentageForecastingService.computeBaselineSplitIndex(n),
                    "Unexpected split for N=" + n);
        }
    }

    @Test
    @DisplayName("7. Duplicate timestamps preserve order and compute accurately")
    void duplicateTimestampsHandledDeterministically() {
        Instant sameTs = FIXED_NOW.minus(2, ChronoUnit.HOURS);
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", sameTs),
                        obs("120.00", sameTs),
                        obs("132.00", sameTs)
                ));
        // baseline=[100,120] avg=110.00; recent=[132] avg=132.00 -> (132-110)/110*100 = +20.00%
        ForecastResult res = service.generateForecast(productId, null, null);
        assertEquals(ForecastStatus.TREND_ESTIMATE, res.status());
        assertEquals(0, new BigDecimal("20.00").compareTo(res.percentageChange()));
    }

    @Test
    @DisplayName("8. Irregular intervals > 14 UTC calendar days trigger seriesDiscontinuous=true")
    void irregularIntervalsDetected() {
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", FIXED_NOW.minus(20, ChronoUnit.DAYS)),
                        obs("105.00", FIXED_NOW.minus(5, ChronoUnit.DAYS)), // 15-day gap (>14)
                        obs("110.00", FIXED_NOW.minus(1, ChronoUnit.DAYS))
                ));
        ForecastResult res = service.generateForecast(productId, null, null);
        assertTrue(res.seriesDiscontinuous());
        assertEquals(ForecastStatus.TREND_ESTIMATE, res.status());
    }

    @Test
    @DisplayName("9. Zero baseline returns INSUFFICIENT_DATA without division by zero")
    void zeroBaselineReturnsInsufficientData() {
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("0.00", FIXED_NOW.minus(3, ChronoUnit.DAYS)),
                        obs("0.00", FIXED_NOW.minus(2, ChronoUnit.DAYS)),
                        obs("50.00", FIXED_NOW.minus(1, ChronoUnit.DAYS))
                ));
        ForecastResult res = service.generateForecast(productId, null, null);
        assertInsufficient(res, 3, "FRESH", false);
        assertEquals("NON_POSITIVE_BASELINE", res.statusReason());
    }

    @Test
    @DisplayName("10, 17. Negative monetary values and future timestamps are defensively rejected")
    void invalidMonetaryAndFutureObservationsRejected() {
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(obs("-1.00", FIXED_NOW.minus(1, ChronoUnit.DAYS))));
        assertThrows(IllegalArgumentException.class, () -> service.generateForecast(productId, null, null));

        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(obs("100.00", FIXED_NOW.plus(1, ChronoUnit.HOURS))));
        assertThrows(IllegalArgumentException.class, () -> service.generateForecast(productId, null, null));
    }

    @Test
    @DisplayName("11-13. Missing product/seller throws ResourceNotFoundException; product-wide vs seller-specific queries isolated")
    void productWideVsSellerSpecificAndMissingEntities() {
        UUID missingProd = UUID.randomUUID();
        when(productRepository.existsById(missingProd)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> service.generateForecast(missingProd, null, null));

        UUID missingSeller = UUID.randomUUID();
        when(sellerRepository.existsById(missingSeller)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> service.generateForecast(productId, missingSeller, null));

        SellerEntity seller = new SellerEntity();
        seller.setId(sellerId);
        when(observationRepository.findEligibleObservationsForProductAndSeller(productId, sellerId))
                .thenReturn(List.of(
                        obsWithSeller("200.00", FIXED_NOW.minus(3, ChronoUnit.DAYS), seller),
                        obsWithSeller("200.00", FIXED_NOW.minus(2, ChronoUnit.DAYS), seller),
                        obsWithSeller("180.00", FIXED_NOW.minus(1, ChronoUnit.DAYS), seller)
                ));

        ForecastResult sellerResult = service.generateForecast(productId, sellerId, 7);
        assertEquals(sellerId, sellerResult.sellerId());
        assertEquals(0, new BigDecimal("-10.00").compareTo(sellerResult.percentageChange()));
        verify(observationRepository, never()).findEligibleObservationsForProduct(productId);
    }

    @Test
    @DisplayName("14-16, 18. Fresh, mixed-freshness, and all-stale series (>168h) use injected Clock deterministically")
    void freshnessRulesAcrossFreshMixedAndAllStaleSeries() {
        // Mixed: oldest is 200h (>168h), latest is 10h (<=168h) -> FRESH
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", FIXED_NOW.minus(200, ChronoUnit.HOURS)),
                        obs("100.00", FIXED_NOW.minus(180, ChronoUnit.HOURS)),
                        obs("105.00", FIXED_NOW.minus(10, ChronoUnit.HOURS))
                ));
        ForecastResult mixed = service.generateForecast(productId, null, null);
        assertEquals("FRESH", mixed.freshnessStatus());
        assertEquals(ForecastStatus.TREND_ESTIMATE, mixed.status());

        // All stale: latest is 169h (>168h) -> TREND_ESTIMATE with STALE and null predictive/confidence fields
        when(observationRepository.findEligibleObservationsForProduct(productId))
                .thenReturn(List.of(
                        obs("100.00", FIXED_NOW.minus(220, ChronoUnit.HOURS)),
                        obs("100.00", FIXED_NOW.minus(190, ChronoUnit.HOURS)),
                        obs("90.00", FIXED_NOW.minus(169, ChronoUnit.HOURS))
                ));
        ForecastResult stale = service.generateForecast(productId, null, null);
        assertEquals("STALE", stale.freshnessStatus());
        assertEquals(ForecastStatus.TREND_ESTIMATE, stale.status());
        assertEquals("STALE_HISTORICAL_TREND_ONLY", stale.statusReason());
        assertEquals(0, new BigDecimal("-10.00").compareTo(stale.percentageChange()));
        assertNull(stale.predictedPrice());
        assertNull(stale.buyConfidenceScore());
        assertNull(stale.uncertaintyInterval());
        assertNull(stale.reliabilityScore());
    }

    @Test
    @DisplayName("20. Invalid horizonDays rejected")
    void invalidHorizonRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.generateForecast(productId, null, 5));
        assertThrows(IllegalArgumentException.class, () -> service.generateForecast(productId, null, 0));
    }

    private void assertInsufficient(ForecastResult r, long expectedN, String expectedFreshness, boolean expectedDiscontinuous) {
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, r.status());
        assertEquals(ForecastMethod.WINDOWED_BASELINE_PERCENTAGE, r.method());
        assertEquals(expectedN, r.eligibleObservationCount());
        assertEquals(expectedFreshness, r.freshnessStatus());
        assertEquals(expectedDiscontinuous, r.seriesDiscontinuous());
        assertNull(r.percentageChange());
        assertNull(r.predictedPrice());
        assertNull(r.buyConfidenceScore());
        assertNull(r.uncertaintyInterval());
        assertNull(r.reliabilityScore());
    }

    private PriceObservationEntity obs(String price, Instant observedAt) {
        return obsWithSeller(price, observedAt, null);
    }

    private PriceObservationEntity obsWithSeller(String price, Instant observedAt, SellerEntity seller) {
        return PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .seller(seller)
                .canonicalPrice(new BigDecimal(price))
                .canonicalCurrency("USD")
                .observedAt(observedAt)
                .provenanceType("LIVE")
                .verificationStatus("VERIFIED")
                .build();
    }
}
