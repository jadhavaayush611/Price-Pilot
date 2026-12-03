package com.pricepilot.intelligence.predictive;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.forecast.evaluation.HorizonEvaluationResult;
import com.pricepilot.intelligence.analytics.PriceAnalyticsService;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seasonality.SeasonalityResponseDTO;
import com.pricepilot.seasonality.SeasonalityService;
import com.pricepilot.seller.SellerEntity;
import com.pricepilot.seller.SellerRepository;
import com.pricepilot.simulation.ExpectedSavingsStatus;
import com.pricepilot.simulation.PriceSimulationEngine;
import com.pricepilot.simulation.SimulationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PredictiveIntelligenceServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock private ProductRepository productRepository;
    @Mock private SellerRepository sellerRepository;
    @Mock private PriceObservationRepository observationRepository;
    @Mock private PriceAnalyticsService priceAnalyticsService;
    @Mock private SeasonalityService seasonalityService;

    private PriceSimulationEngine realSimulationEngine;
    private PredictiveIntelligenceService service;

    private UUID productId;
    private ProductEntity product;

    @BeforeEach
    void setUp() {
        realSimulationEngine = new PriceSimulationEngine();
        service = new PredictiveIntelligenceService(
                productRepository,
                sellerRepository,
                observationRepository,
                realSimulationEngine,
                priceAnalyticsService,
                seasonalityService,
                FIXED_CLOCK
        );
        productId = UUID.randomUUID();
        product = ProductEntity.builder()
                .name("WU-10 Test Product")
                .category("Electronics")
                .archived(false)
                .build();
        product.setId(productId);
    }

    @Test
    void excludesSimulatedAndUnverifiedAndAbstainsWhenDistinctDaysBelow3() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        // 2 genuine verified days + 2 ineligible (SIMULATED / UNVERIFIED) -> distinctGenuineDays == 2 < 3
        List<PriceObservationEntity> repoResults = List.of(
                obs(null, "100.00", 2, "LIVE", "VERIFIED"),
                obs(null, "101.00", 1, "OFFLINE_SNAPSHOT", "VERIFIED"),
                obs(null, "50.00", 3, "SIMULATED", "VERIFIED"),
                obs(null, "60.00", 4, "LIVE", "UNVERIFIED")
        );
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(repoResults);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.INSUFFICIENT_DATA)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, null);

        assertEquals(PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, res.forecastEligibility());
        assertEquals(2, res.distinctGenuineDays());
        assertEquals(3, res.horizons().size());
        for (PredictiveIntelligenceResponseDTO.HorizonForecastDTO h : res.horizons()) {
            assertEquals(PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA, h.forecastEligibility());
            assertNull(h.pointForecast());
            assertNotNull(h.trajectoryPoints());
            assertTrue(h.trajectoryPoints().isEmpty());
            assertNull(h.interval80());
            assertNull(h.interval95());
            assertNull(h.dropProbability());
            assertEquals(CalibrationTier.TIER_3, h.calibrationTier());
            assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, h.probabilityCalibrationStatus());
        }
    }

    @Test
    void threeToFourDistinctDaysReturnsProvisionalPointOnlyWithEmptyTrajectories() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
        List<PriceObservationEntity> obsList = List.of(
                obs(null, "120.00", 3, "LIVE", "VERIFIED"),
                obs(null, "115.00", 2, "LIVE", "VERIFIED"),
                obs(null, "110.00", 1, "LIVE", "VERIFIED")
        );
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.GOOD_TIME)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, null);

        assertEquals(PurchaseSignalGenerator.ForecastEligibility.PROVISIONAL_POINT_ONLY, res.forecastEligibility());
        assertEquals(3, res.distinctGenuineDays());
        assertEquals(3, res.genuineObservationCount());
        for (PredictiveIntelligenceResponseDTO.HorizonForecastDTO h : res.horizons()) {
            assertEquals(PurchaseSignalGenerator.ForecastEligibility.PROVISIONAL_POINT_ONLY, h.forecastEligibility());
            assertEquals(new BigDecimal("110.00"), h.currentOriginPrice());
            assertNotNull(h.trajectoryPoints());
            assertTrue(h.trajectoryPoints().isEmpty(), "trajectoryPoints must be empty array for 3 <= N < 5");
            assertNull(h.interval80());
            assertNull(h.interval95());
            assertNull(h.dropProbability());
        }
    }

    @Test
    void fivePlusDaysWithLongHistoryBuildsTrajectoriesAndPreservesHistoricalSeriesMetadata() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        // 80 daily observations with a 2-day gap -> N = 79 >= 5, N_train >= 30
        List<PriceObservationEntity> obsList = new ArrayList<>();
        for (int daysAgo = 80; daysAgo >= 1; daysAgo--) {
            if (daysAgo == 10) {
                continue; // 2-day gap
            }
            BigDecimal price = BigDecimal.valueOf(200.0 - (80 - daysAgo) * 0.5);
            obsList.add(obs(null, price.toPlainString(), daysAgo, "LIVE", "VERIFIED"));
        }
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.WAIT)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, "US");

        assertEquals(PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, res.forecastEligibility());
        assertEquals(79, res.distinctGenuineDays());
        assertEquals(79, res.genuineObservationCount());
        assertEquals(2L, res.longestGapDays());
        assertFalse(res.discontinuous());
        assertFalse(res.stale());
        assertEquals(NOW.minus(1, ChronoUnit.DAYS), res.latestGenuineObservedAt());
        assertEquals(80, res.dailyResampledSeries().size()); // 79 genuine + 1 forward-filled day
        assertEquals(1, res.dailyResampledSeries().stream().filter(d -> !d.genuineObservation()).count());

        PredictiveIntelligenceResponseDTO.HorizonForecastDTO h7 = res.horizons().get(0);
        assertEquals(7, h7.horizonDays());
        assertNotNull(h7.pointForecast());
        assertEquals(7, h7.trajectoryPoints().size());
        assertEquals(1, h7.trajectoryPoints().get(0).dayOffset());
        assertEquals(7, h7.trajectoryPoints().get(6).dayOffset());
    }

    @Test
    void suppressesDropProbabilityForTier2Tier3DistributionShiftAndAllClaimBFailures() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
        List<PriceObservationEntity> obsList = new ArrayList<>();
        for (int i = 10; i >= 1; i--) {
            obsList.add(obs(null, "100.00", i, "LIVE", "VERIFIED"));
        }
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder().productId(productId).purchaseSignal(PurchaseSignal.NEUTRAL).build());

        List<CalibrationStatus> failureStatuses = List.of(
                CalibrationStatus.PROVISIONAL_PARAMETRIC,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT,
                CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE,
                CalibrationStatus.UNCALIBRATED_SPARSE_BINS,
                CalibrationStatus.UNCALIBRATED_ZERO_VARIANCE,
                CalibrationStatus.UNCALIBRATED_METRIC_FAILURE
        );

        for (CalibrationStatus status : failureStatuses) {
            PriceSimulationEngine simMock = mock(PriceSimulationEngine.class);
            CalibrationTier tier = switch (status) {
                case PROVISIONAL_PARAMETRIC -> CalibrationTier.TIER_2;
                case INSUFFICIENT_CALIBRATION_DATA -> CalibrationTier.TIER_3;
                default -> CalibrationTier.TIER_1;
            };
            when(simMock.simulate(any(HorizonEvaluationResult.class))).thenAnswer(inv -> {
                HorizonEvaluationResult hr = inv.getArgument(0);
                return new SimulationResult(
                        productId, null, hr.horizonDays(),
                        new BigDecimal("100.00"), new BigDecimal("98.00"), null,
                        tier, status, status, status,
                        tier == CalibrationTier.TIER_1 ? 30 : 10,
                        tier == CalibrationTier.TIER_1 ? 30 : 10,
                        null, null, ExpectedSavingsStatus.SUPPRESSED,
                        null, status, "Status " + status, NOW
                );
            });

            PredictiveIntelligenceService testSvc = new PredictiveIntelligenceService(
                    productRepository, sellerRepository, observationRepository,
                    simMock, priceAnalyticsService, seasonalityService, FIXED_CLOCK);

            PredictiveIntelligenceResponseDTO res = testSvc.getPredictiveIntelligence(productId, null, null);
            for (PredictiveIntelligenceResponseDTO.HorizonForecastDTO h : res.horizons()) {
                assertNull(h.dropProbability(), "dropProbability must be null for " + status);
                assertEquals(status, h.probabilityCalibrationStatus());
                assertEquals(tier, h.calibrationTier());
                if (tier == CalibrationTier.TIER_3 || status == CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT) {
                    assertNull(h.interval80());
                    assertNull(h.interval95());
                }
            }
        }
    }

    @Test
    void isolatesSeasonalityFailureAndValidatesSellerFiltering() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        UUID missingSeller = UUID.randomUUID();
        when(sellerRepository.existsById(missingSeller)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class,
                () -> service.getPredictiveIntelligence(productId, missingSeller, null));

        UUID validSeller = UUID.randomUUID();
        when(sellerRepository.existsById(validSeller)).thenReturn(true);
        SellerEntity seller = SellerEntity.builder().name("Seller One").build();
        seller.setId(validSeller);
        when(observationRepository.findEligibleObservationsForProductAndSellerAsOf(productId, validSeller, NOW))
                .thenReturn(List.of(
                        obs(seller, "90.00", 3, "LIVE", "VERIFIED"),
                        obs(seller, "91.00", 2, "LIVE", "VERIFIED"),
                        obs(seller, "92.00", 1, "LIVE", "VERIFIED")
                ));
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder().productId(productId).purchaseSignal(PurchaseSignal.NEUTRAL).build());
        when(seasonalityService.getSeasonality(any(), anyBoolean(), any(), any(), any(), anyInt()))
                .thenThrow(new RuntimeException("Simulated seasonality DB outage"));

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, validSeller, "US");
        verify(observationRepository).findEligibleObservationsForProductAndSellerAsOf(productId, validSeller, NOW);
        assertEquals(validSeller, res.sellerId());
        assertEquals("UNAVAILABLE", res.seasonality().status());
        assertNull(res.seasonality().data());
    }

    @Test
    void exactN5BoundaryIsCurveEligibleButStillRespectsTrainingGate() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
        List<PriceObservationEntity> obsList = List.of(
                obs(null, "125.00", 5, "LIVE", "VERIFIED"),
                obs(null, "122.00", 4, "LIVE", "VERIFIED"),
                obs(null, "120.00", 3, "LIVE", "VERIFIED"),
                obs(null, "118.00", 2, "LIVE", "VERIFIED"),
                obs(null, "115.00", 1, "LIVE", "VERIFIED")
        );
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.GOOD_TIME)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, null);

        assertEquals(PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, res.forecastEligibility());
        assertEquals(5, res.distinctGenuineDays());
        assertEquals(3, res.horizons().size());
        for (PredictiveIntelligenceResponseDTO.HorizonForecastDTO h : res.horizons()) {
            assertEquals(PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE, h.forecastEligibility());
            assertEquals(new BigDecimal("115.00"), h.currentOriginPrice());
            assertNull(h.pointForecast(), "N_train < 30 must still suppress pointForecast");
            assertNotNull(h.trajectoryPoints());
            assertTrue(h.trajectoryPoints().isEmpty(), "N_train < 30 must still yield empty trajectoryPoints");
            assertNull(h.interval80());
            assertNull(h.interval95());
            assertNull(h.dropProbability());
            assertEquals(CalibrationTier.TIER_3, h.calibrationTier());
        }
    }

    @Test
    void discontinuousAndStaleFlagsPropagateAndCarriedForwardPointsAreNonGenuine() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        // Latest observation is 10 days ago (> 7 days -> stale = true); gap from day 30 to day 10 is 20 days (> 14 -> discontinuous = true)
        List<PriceObservationEntity> obsList = List.of(
                obs(null, "100.00", 32, "LIVE", "VERIFIED"),
                obs(null, "102.00", 31, "LIVE", "VERIFIED"),
                obs(null, "105.00", 30, "LIVE", "VERIFIED"),
                obs(null, "110.00", 10, "LIVE", "VERIFIED")
        );
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.NEUTRAL)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, null);

        assertEquals(4, res.distinctGenuineDays());
        assertEquals(20L, res.longestGapDays());
        assertTrue(res.discontinuous());
        assertTrue(res.stale());
        assertEquals(NOW.minus(10, ChronoUnit.DAYS), res.latestGenuineObservedAt());
        assertEquals(23, res.dailyResampledSeries().size());
        assertEquals(4, res.dailyResampledSeries().stream().filter(PredictiveIntelligenceResponseDTO.DailyResampledPointDTO::genuineObservation).count());
        assertEquals(19, res.dailyResampledSeries().stream().filter(p -> !p.genuineObservation()).count());
    }

    @Test
    void positiveTier1EvaluationPopulatesIntervalsAndRespectsClaimBGates() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        // 1,100 daily observations -> ~220 days in D_calib and ~220 days in D_eval -> M_calib >= 30 and M_eval >= 30 for h=7 (Tier 1)
        List<PriceObservationEntity> obsList = new ArrayList<>();
        for (int daysAgo = 1100; daysAgo >= 1; daysAgo--) {
            double cycle = Math.sin(daysAgo * 0.25) * 12.0 + Math.cos(daysAgo * 0.07) * 5.0;
            BigDecimal price = BigDecimal.valueOf(150.0 + cycle).setScale(2, java.math.RoundingMode.HALF_UP);
            obsList.add(obs(null, price.toPlainString(), daysAgo, "LIVE", "VERIFIED"));
        }
        when(observationRepository.findEligibleObservationsForProductAsOf(productId, NOW)).thenReturn(obsList);
        when(priceAnalyticsService.getProductAnalytics(productId)).thenReturn(
                ProductAnalyticsResponseDTO.builder()
                        .productId(productId)
                        .purchaseSignal(PurchaseSignal.MONITOR)
                        .build());

        PredictiveIntelligenceResponseDTO res = service.getPredictiveIntelligence(productId, null, null);

        PredictiveIntelligenceResponseDTO.HorizonForecastDTO h7 = res.horizons().get(0);
        assertEquals(7, h7.horizonDays());
        assertEquals(CalibrationTier.TIER_1, h7.calibrationTier());
        assertTrue(h7.calibrationSampleCount() >= 30);
        assertTrue(h7.evaluationSampleCount() >= 30);
        assertNotNull(h7.pointForecast());
        assertEquals(7, h7.trajectoryPoints().size());

        // Intervals are populated when Claim A passes and not shifted
        if (h7.intervalCoverageStatus() == CalibrationStatus.CALIBRATED) {
            assertNotNull(h7.interval80());
            assertNotNull(h7.interval95());
            assertNotNull(h7.expectedSavings());
            assertTrue(h7.expectedSavingsStatus() == ExpectedSavingsStatus.VALIDATED_EMPIRICAL
                    || h7.expectedSavingsStatus() == ExpectedSavingsStatus.EMPIRICAL_UNVALIDATED_PROBABILITY);
        }

        // dropProbability is populated iff Claim B passed (CALIBRATED) and strictly null otherwise
        if (h7.probabilityCalibrationStatus() == CalibrationStatus.CALIBRATED) {
            assertNotNull(h7.dropProbability());
            assertTrue(h7.dropProbability().compareTo(BigDecimal.ZERO) >= 0
                    && h7.dropProbability().compareTo(BigDecimal.ONE) <= 0);
        } else {
            assertNull(h7.dropProbability());
        }
    }

    private PriceObservationEntity obs(SellerEntity seller, String price, int daysAgo,
                                       String provenance, String verification) {
        Instant observedAt = NOW.minus(daysAgo, ChronoUnit.DAYS);
        return PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .product(product)
                .seller(seller)
                .providerId("TEST_PROVIDER")
                .sourceIdentifier("src")
                .rawPrice(new BigDecimal(price))
                .rawCurrency("USD")
                .canonicalPrice(new BigDecimal(price))
                .canonicalCurrency("USD")
                .exchangeRate(BigDecimal.ONE)
                .exchangeRateSource("IDENTITY")
                .exchangeRateTimestamp(observedAt)
                .observedAt(observedAt)
                .provenanceType(provenance)
                .verificationStatus(verification)
                .idempotencyKey(UUID.randomUUID().toString().replace("-", "") + "0".repeat(32))
                .createdAt(NOW)
                .build();
    }
}
