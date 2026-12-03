package com.pricepilot.intelligence.predictive;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.forecast.evaluation.CalibrationResult;
import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.forecast.evaluation.DailyPricePoint;
import com.pricepilot.forecast.evaluation.FittedForecastModel;
import com.pricepilot.forecast.evaluation.ForecastEvaluationHarness;
import com.pricepilot.forecast.evaluation.ForecastModelType;
import com.pricepilot.forecast.evaluation.HorizonEvaluationResult;
import com.pricepilot.forecast.evaluation.PointForecastModels;
import com.pricepilot.forecast.evaluation.PredictionInterval;
import com.pricepilot.forecast.evaluation.ResampledDailySeries;
import com.pricepilot.forecast.evaluation.UtcDailySeriesResampler;
import com.pricepilot.intelligence.analytics.PriceAnalyticsService;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.intelligence.predictive.PredictiveIntelligenceResponseDTO.DailyResampledPointDTO;
import com.pricepilot.intelligence.predictive.PredictiveIntelligenceResponseDTO.HistoricalObservationDTO;
import com.pricepilot.intelligence.predictive.PredictiveIntelligenceResponseDTO.HorizonForecastDTO;
import com.pricepilot.intelligence.predictive.PredictiveIntelligenceResponseDTO.SeasonalityMetadataDTO;
import com.pricepilot.intelligence.predictive.PredictiveIntelligenceResponseDTO.TrajectoryPointDTO;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seasonality.SeasonalityResponseDTO;
import com.pricepilot.seasonality.SeasonalityService;
import com.pricepilot.seller.SellerRepository;
import com.pricepilot.simulation.ExpectedSavingsStatus;
import com.pricepilot.simulation.PriceSimulationEngine;
import com.pricepilot.simulation.SimulationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Read-only orchestrator for WU-10 composite predictive intelligence ({@code /api/v1/intelligence/predictive/{productId}}).
 * Directly reuses ADR-17 observation queries, {@link UtcDailySeriesResampler}, {@link ForecastEvaluationHarness},
 * {@link PriceSimulationEngine}, {@link PriceAnalyticsService}, and {@link SeasonalityService}.
 */
@Service
public class PredictiveIntelligenceService {

    private static final Logger log = LoggerFactory.getLogger(PredictiveIntelligenceService.class);
    private static final List<Integer> HORIZONS = List.of(7, 14, 30);
    private static final int SEASONALITY_LOOKAHEAD_DAYS = 30;
    private static final int SEASONALITY_LIMIT = 20;

    private final ProductRepository productRepository;
    private final SellerRepository sellerRepository;
    private final PriceObservationRepository observationRepository;
    private final PriceSimulationEngine simulationEngine;
    private final PriceAnalyticsService priceAnalyticsService;
    private final SeasonalityService seasonalityService;
    private final Clock clock;

    @Autowired
    public PredictiveIntelligenceService(
            ProductRepository productRepository,
            SellerRepository sellerRepository,
            PriceObservationRepository observationRepository,
            PriceSimulationEngine simulationEngine,
            @Qualifier("intelligencePriceAnalyticsService") PriceAnalyticsService priceAnalyticsService,
            SeasonalityService seasonalityService) {
        this(productRepository, sellerRepository, observationRepository, simulationEngine,
                priceAnalyticsService, seasonalityService, Clock.systemUTC());
    }

    public PredictiveIntelligenceService(
            ProductRepository productRepository,
            SellerRepository sellerRepository,
            PriceObservationRepository observationRepository,
            PriceSimulationEngine simulationEngine,
            PriceAnalyticsService priceAnalyticsService,
            SeasonalityService seasonalityService,
            Clock clock) {
        this.productRepository = productRepository;
        this.sellerRepository = sellerRepository;
        this.observationRepository = observationRepository;
        this.simulationEngine = simulationEngine;
        this.priceAnalyticsService = priceAnalyticsService;
        this.seasonalityService = seasonalityService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PredictiveIntelligenceResponseDTO getPredictiveIntelligence(UUID productId, UUID sellerId, String region) {
        if (productId == null) {
            throw new IllegalArgumentException("productId must not be null");
        }

        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));

        if (sellerId != null && !sellerRepository.existsById(sellerId)) {
            throw new ResourceNotFoundException("Seller not found: " + sellerId);
        }

        Instant asOf = clock.instant().truncatedTo(ChronoUnit.SECONDS);

        List<PriceObservationEntity> eligibleObservations = sellerId == null
                ? observationRepository.findEligibleObservationsForProductAsOf(productId, asOf)
                : observationRepository.findEligibleObservationsForProductAndSellerAsOf(productId, sellerId, asOf);

        ResampledDailySeries resampled = UtcDailySeriesResampler.resample(eligibleObservations, asOf);
        int distinctGenuineDays = resampled.distinctGenuineDays();
        PurchaseSignalGenerator.ForecastEligibility eligibility =
                PurchaseSignalGenerator.classifyForecastEligibility(distinctGenuineDays);

        List<HistoricalObservationDTO> historicalDtos = eligibleObservations.stream()
                .map(o -> new HistoricalObservationDTO(
                        o.getId(),
                        o.getSeller() != null ? o.getSeller().getId() : null,
                        o.getObservedAt(),
                        o.getRawPrice(),
                        o.getRawCurrency(),
                        o.getCanonicalPrice(),
                        o.getCanonicalCurrency(),
                        o.getProvenanceType(),
                        o.getVerificationStatus()
                ))
                .toList();

        List<DailyResampledPointDTO> dailyDtos = resampled.points().stream()
                .map(p -> new DailyResampledPointDTO(
                        p.utcDate(),
                        p.priceUsd(),
                        p.actualObservation(),
                        p.sourceObservedAt()
                ))
                .toList();

        List<HorizonForecastDTO> horizonDtos = new ArrayList<>(HORIZONS.size());
        for (int horizonDays : HORIZONS) {
            if (eligibility == PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA) {
                horizonDtos.add(abstainedHorizon(horizonDays));
            } else {
                horizonDtos.add(evaluateSingleHorizon(
                        productId, sellerId, horizonDays, eligibleObservations, resampled, eligibility, asOf));
            }
        }

        ProductAnalyticsResponseDTO analytics = null;
        if (priceAnalyticsService != null) {
            analytics = priceAnalyticsService.getProductAnalytics(productId);
        }
        PurchaseSignal purchaseSignal = analytics != null && analytics.getPurchaseSignal() != null
                ? analytics.getPurchaseSignal()
                : PurchaseSignal.INSUFFICIENT_DATA;
        PurchaseSignalGenerator.TimingDecision timingDecision = analytics != null ? analytics.getTimingDecision() : null;

        SeasonalityMetadataDTO seasonality = resolveSeasonalitySafely(product.getCategory(), region, asOf);

        return new PredictiveIntelligenceResponseDTO(
                product.getId(),
                product.getName(),
                product.getCategory(),
                sellerId,
                "USD",
                eligibility,
                eligibleObservations.size(),
                distinctGenuineDays,
                resampled.longestGapDays(),
                resampled.discontinuous(),
                resampled.stale(),
                resampled.latestObservedAt(),
                historicalDtos,
                dailyDtos,
                List.copyOf(horizonDtos),
                purchaseSignal,
                timingDecision,
                seasonality,
                asOf
        );
    }

    private HorizonForecastDTO evaluateSingleHorizon(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            List<PriceObservationEntity> eligibleObservations,
            ResampledDailySeries resampled,
            PurchaseSignalGenerator.ForecastEligibility eligibility,
            Instant asOf) {
        HorizonEvaluationResult evalResult = ForecastEvaluationHarness.evaluateHorizon(
                productId, sellerId, horizonDays, eligibleObservations, asOf);
        SimulationResult simResult = simulationEngine.simulate(evalResult);

        BigDecimal originPrice = evalResult.currentOriginPrice();
        if (originPrice == null && !resampled.points().isEmpty()) {
            originPrice = resampled.points().get(resampled.points().size() - 1).priceUsd();
        }

        BigDecimal pointForecast = evalResult.currentPointForecast();

        List<TrajectoryPointDTO> trajectoryPoints = List.of();
        if (eligibility == PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE
                && pointForecast != null
                && !resampled.points().isEmpty()) {
            trajectoryPoints = buildTrajectoryPoints(resampled.points(), horizonDays, resolveSelectedModel(evalResult));
        }

        PredictionInterval interval80 = null;
        PredictionInterval interval95 = null;
        CalibrationResult cal = evalResult.calibrationResult();
        if (eligibility == PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE
                && cal != null
                && simResult.calibrationTier() != CalibrationTier.TIER_3
                && simResult.intervalCoverageStatus() != CalibrationStatus.UNCALIBRATED_DISTRIBUTION_SHIFT) {
            interval80 = cal.interval80();
            interval95 = cal.interval95();
        }

        return new HorizonForecastDTO(
                horizonDays,
                eligibility,
                evalResult.selectedModel(),
                originPrice,
                pointForecast,
                trajectoryPoints,
                interval80,
                interval95,
                simResult.calibrationTier(),
                simResult.overallCalibrationStatus(),
                simResult.intervalCoverageStatus(),
                simResult.probabilityCalibrationStatus(),
                simResult.calibrationSampleCount(),
                simResult.evaluationSampleCount(),
                simResult.dropProbability(),
                simResult.expectedSavings(),
                simResult.expectedSavingsStatus(),
                simResult.potentialUpwardExposure(),
                simResult.upwardExposureStatus(),
                simResult.statusReason()
        );
    }

    private FittedForecastModel resolveSelectedModel(HorizonEvaluationResult evalResult) {
        if (evalResult.selectedModel() == ForecastModelType.HOLT && evalResult.fittedHoltModel() != null) {
            return evalResult.fittedHoltModel();
        }
        if (evalResult.selectedModel() == ForecastModelType.SES && evalResult.fittedSesModel() != null) {
            return evalResult.fittedSesModel();
        }
        return new FittedForecastModel(ForecastModelType.NAIVE_DRIFT, 0.0, 0.0, true, "NAIVE_DRIFT");
    }

    private List<TrajectoryPointDTO> buildTrajectoryPoints(
            List<DailyPricePoint> points,
            int horizonDays,
            FittedForecastModel model) {
        int originIndex = points.size() - 1;
        LocalDate originDate = points.get(originIndex).utcDate();
        List<TrajectoryPointDTO> trajectory = new ArrayList<>(horizonDays);
        for (int step = 1; step <= horizonDays; step++) {
            BigDecimal predicted = PointForecastModels.forecastAtOrigin(points, originIndex, step, model);
            trajectory.add(new TrajectoryPointDTO(step, originDate.plusDays(step), predicted));
        }
        return List.copyOf(trajectory);
    }

    private HorizonForecastDTO abstainedHorizon(int horizonDays) {
        return new HorizonForecastDTO(
                horizonDays,
                PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA,
                ForecastModelType.NAIVE_DRIFT,
                null,
                null,
                List.of(),
                null,
                null,
                CalibrationTier.TIER_3,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                0,
                0,
                null,
                null,
                ExpectedSavingsStatus.SUPPRESSED,
                null,
                CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA,
                "Insufficient genuine observation days (N < 3)"
        );
    }

    private SeasonalityMetadataDTO resolveSeasonalitySafely(String category, String region, Instant asOf) {
        if (seasonalityService == null) {
            return SeasonalityMetadataDTO.unavailable();
        }
        try {
            SeasonalityResponseDTO response = seasonalityService.getSeasonality(
                    region,
                    true,
                    category,
                    asOf,
                    asOf.plus(SEASONALITY_LOOKAHEAD_DAYS, ChronoUnit.DAYS),
                    SEASONALITY_LIMIT
            );
            return SeasonalityMetadataDTO.available(response);
        } catch (Exception ex) {
            log.warn("Seasonality lookup failed for category '{}' and region '{}': {}",
                    category, region, ex.getMessage());
            return SeasonalityMetadataDTO.unavailable();
        }
    }
}
