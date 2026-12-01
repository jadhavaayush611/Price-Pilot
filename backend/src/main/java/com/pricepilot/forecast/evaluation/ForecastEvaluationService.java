package com.pricepilot.forecast.evaluation;

import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seller.SellerEntity;
import com.pricepilot.seller.SellerRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Spring-managed walk-forward evaluation service that queries ADR-17 eligible observations
 * up to {@code asOf}, runs {@link ForecastEvaluationHarness}, and persists auditable
 * evaluation records without altering WU-04's interim forecasting behavior.
 */
@Service
public class ForecastEvaluationService {

    private final PriceObservationRepository observationRepository;
    private final PriceForecastEvaluationRepository evaluationRepository;
    private final ProductRepository productRepository;
    private final SellerRepository sellerRepository;
    private final Clock clock;

    @Autowired
    public ForecastEvaluationService(
            PriceObservationRepository observationRepository,
            PriceForecastEvaluationRepository evaluationRepository,
            ProductRepository productRepository,
            SellerRepository sellerRepository) {
        this(observationRepository, evaluationRepository, productRepository, sellerRepository, Clock.systemUTC());
    }

    public ForecastEvaluationService(
            PriceObservationRepository observationRepository,
            PriceForecastEvaluationRepository evaluationRepository,
            ProductRepository productRepository,
            SellerRepository sellerRepository,
            Clock clock) {
        this.observationRepository = observationRepository;
        this.evaluationRepository = evaluationRepository;
        this.productRepository = productRepository;
        this.sellerRepository = sellerRepository;
        this.clock = clock;
    }

    @Transactional
    public HorizonEvaluationResult evaluateAndPersist(
            UUID productId,
            UUID sellerId,
            int horizonDays,
            Instant asOf,
            boolean isTestFixture) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        SellerEntity seller = null;
        if (sellerId != null) {
            seller = sellerRepository.findById(sellerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Seller not found: " + sellerId));
        }

        Instant resolvedAsOf = asOf != null ? asOf : clock.instant();
        List<PriceObservationEntity> eligible = sellerId == null
                ? observationRepository.findEligibleObservationsForProductAsOf(productId, resolvedAsOf)
                : observationRepository.findEligibleObservationsForProductAndSellerAsOf(productId, sellerId, resolvedAsOf);

        HorizonEvaluationResult result = ForecastEvaluationHarness.evaluateHorizon(
                productId, sellerId, horizonDays, eligible, resolvedAsOf);

        PriceForecastEvaluationEntity entity = toEntity(result, product, seller, isTestFixture);
        evaluationRepository.save(entity);
        return result;
    }

    private PriceForecastEvaluationEntity toEntity(
            HorizonEvaluationResult r, ProductEntity product, SellerEntity seller, boolean isTestFixture) {
        CalibrationResult cal = r.calibrationResult();
        BrierEceGateEvaluator.GateEvaluationResult gate = cal.claimBGateResult();
        FittedForecastModel activeModel = r.selectedModel() == ForecastModelType.HOLT
                ? r.fittedHoltModel()
                : null;

        String binJson = gate != null ? Arrays.toString(gate.binCounts()) : "[]";
        String gateJson = gate != null
                ? String.format("{\"c1\":%s,\"c2\":%s,\"c3\":%s,\"c4\":%s,\"c5\":%s}",
                gate.criterion1SampleSizePassed(),
                gate.criterion2VariancePassed(),
                gate.criterion3BinPopulationPassed(),
                gate.criterion4PositiveSkillPassed(),
                gate.criterion5EcePassed())
                : "{}";

        return PriceForecastEvaluationEntity.builder()
                .id(UUID.randomUUID())
                .evaluationRunId(r.evaluationRunId())
                .product(product)
                .seller(seller)
                .horizonDays(r.horizonDays())
                .selectedModel(r.selectedModel().name())
                .modelAlpha(activeModel != null ? BigDecimal.valueOf(activeModel.alpha()).setScale(4, RoundingMode.HALF_UP) : null)
                .modelBeta(activeModel != null ? BigDecimal.valueOf(activeModel.beta()).setScale(4, RoundingMode.HALF_UP) : null)
                .calibrationTier(cal.tier().name())
                .calibrationStatus(cal.calibrationStatus().name())
                .intervalCoverageStatus(cal.intervalCoverageStatus().name())
                .probabilityCalibrationStatus(cal.probabilityCalibrationStatus().name())
                .distributionShiftStatus(cal.distributionShiftResult() != null ? cal.distributionShiftResult().state().name() : null)
                .trainingDistinctDays(r.trainingDistinctDays())
                .calibrationSampleCount(cal.calibrationSampleCount())
                .evaluationSampleCount(cal.evaluationSampleCount())
                .holtMae(r.benchmarkComparison() != null ? r.benchmarkComparison().holtMae() : null)
                .naiveDriftMae(r.benchmarkComparison() != null ? r.benchmarkComparison().naiveDriftMae() : null)
                .benchmarkTestPoints(r.benchmarkComparison() != null ? r.benchmarkComparison().testPointCount() : 0)
                .fallbackReason(r.benchmarkComparison() != null ? r.benchmarkComparison().fallbackReason() : "INSUFFICIENT_TRAINING_DAYS")
                .currentOriginPriceUsd(r.currentOriginPrice())
                .currentPointForecastUsd(r.currentPointForecast())
                .interval80LowerUsd(cal.interval80() != null ? cal.interval80().lowerBound() : null)
                .interval80UpperUsd(cal.interval80() != null ? cal.interval80().upperBound() : null)
                .interval95LowerUsd(cal.interval95() != null ? cal.interval95().lowerBound() : null)
                .interval95UpperUsd(cal.interval95() != null ? cal.interval95().upperBound() : null)
                .observedCoverage80(toScaled4(cal.observedCoverage80()))
                .observedCoverage95(toScaled4(cal.observedCoverage95()))
                .dropProbability(cal.dropProbability())
                .brierScore(gate != null ? toScaled6(gate.brierScore()) : null)
                .brierClimatology(gate != null && Double.isFinite(gate.brierClimatology()) ? toScaled6(gate.brierClimatology()) : null)
                .brierSkillScore(gate != null && Double.isFinite(gate.brierSkillScore()) ? toScaled6(gate.brierSkillScore()) : null)
                .expectedCalibrationError(gate != null ? toScaled6(gate.expectedCalibrationError()) : null)
                .binPopulationsJson(binJson)
                .gateOutcomesJson(gateJson)
                .testFixture(isTestFixture)
                .algorithmVersion(ForecastEvaluationHarness.ALGORITHM_VERSION)
                .asOfTimestamp(r.evaluatedAt())
                .build();
    }

    private static BigDecimal toScaled4(Double d) {
        if (d == null || !Double.isFinite(d)) return null;
        return BigDecimal.valueOf(d).setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal toScaled6(double d) {
        if (!Double.isFinite(d)) return null;
        return BigDecimal.valueOf(d).setScale(6, RoundingMode.HALF_UP);
    }
}
