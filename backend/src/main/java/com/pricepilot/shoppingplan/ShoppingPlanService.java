package com.pricepilot.shoppingplan;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.exception.ProductArchivedException;
import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.forecast.evaluation.ForecastEvaluationHarness;
import com.pricepilot.forecast.evaluation.HorizonEvaluationResult;
import com.pricepilot.intelligence.analytics.PriceAnalyticsService;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.simulation.PriceSimulationEngine;
import com.pricepilot.simulation.SimulationResult;
import com.pricepilot.user.UserEntity;
import com.pricepilot.user.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Transactional service for structured shopping plans (WU-09 / ADR-11).
 * Enforces BOLA ownership, canonical lifecycle transitions, pessimistic locking on
 * parent plans during item/recalculation mutations, and WU-05/WU-07 evidence gates.
 */
@Service
public class ShoppingPlanService {

    private static final int DEFAULT_HORIZON_DAYS = 7;

    private final ShoppingPlanRepository planRepository;
    private final ShoppingPlanItemRepository itemRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final PriceObservationRepository observationRepository;
    private final PriceSimulationEngine simulationEngine;
    private final PriceAnalyticsService priceAnalyticsService;
    private final Clock clock;

    @Autowired
    public ShoppingPlanService(
            ShoppingPlanRepository planRepository,
            ShoppingPlanItemRepository itemRepository,
            UserRepository userRepository,
            ProductRepository productRepository,
            PriceObservationRepository observationRepository,
            PriceSimulationEngine simulationEngine,
            @Qualifier("intelligencePriceAnalyticsService") PriceAnalyticsService priceAnalyticsService) {
        this(planRepository, itemRepository, userRepository, productRepository,
                observationRepository, simulationEngine, priceAnalyticsService, Clock.systemUTC());
    }

    public ShoppingPlanService(
            ShoppingPlanRepository planRepository,
            ShoppingPlanItemRepository itemRepository,
            UserRepository userRepository,
            ProductRepository productRepository,
            PriceObservationRepository observationRepository,
            PriceSimulationEngine simulationEngine,
            PriceAnalyticsService priceAnalyticsService,
            Clock clock) {
        this.planRepository = planRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.observationRepository = observationRepository;
        this.simulationEngine = simulationEngine;
        this.priceAnalyticsService = priceAnalyticsService;
        this.clock = clock;
    }

    @Transactional
    public ShoppingPlanResponseDTO createPlan(UUID userId, CreateShoppingPlanRequestDTO request) {
        UserEntity user = userRepository.getReferenceById(userId);
        Instant now = clock.instant();
        ShoppingPlanEntity plan = ShoppingPlanEntity.builder()
                .id(UUID.randomUUID())
                .user(user)
                .name(request.name().trim())
                .description(request.description() != null ? request.description().trim() : null)
                .status(ShoppingPlanStatus.DRAFT)
                .budgetLimit(request.budgetLimit() != null ? request.budgetLimit().setScale(2, RoundingMode.HALF_UP) : null)
                .currency("USD")
                .totalEstimatedCost(new BigDecimal("0.00"))
                .totalExpectedSavings(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
        ShoppingPlanEntity saved = planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(saved, List.of());
    }

    @Transactional(readOnly = true)
    public Page<ShoppingPlanResponseDTO> listPlans(UUID userId, Pageable pageable) {
        return planRepository.findAllByUserIdOrderByUpdatedAtDesc(userId, pageable)
                .map(plan -> ShoppingPlanResponseDTO.fromEntity(plan, itemRepository.findAllByPlanIdWithProduct(plan.getId())));
    }

    @Transactional(readOnly = true)
    public ShoppingPlanResponseDTO getPlan(UUID userId, UUID planId) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserId(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));
        List<ShoppingPlanItemEntity> items = itemRepository.findAllByPlanIdWithProduct(plan.getId());
        return ShoppingPlanResponseDTO.fromEntity(plan, items);
    }

    @Transactional
    public ShoppingPlanResponseDTO updatePlan(UUID userId, UUID planId, UpdateShoppingPlanRequestDTO request) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserIdForUpdate(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));

        if (plan.getStatus().isTerminal()) {
            throw new ShoppingPlanConflictException("Cannot update terminal ARCHIVED shopping plan");
        }

        if (request.status() != null && request.status() != plan.getStatus()) {
            if (!plan.getStatus().canTransitionTo(request.status())) {
                throw new ShoppingPlanConflictException(
                        "Invalid shopping plan status transition: " + plan.getStatus() + " -> " + request.status());
            }
            plan.setStatus(request.status());
        }
        if (request.name() != null && !request.name().isBlank()) {
            plan.setName(request.name().trim());
        }
        if (request.description() != null) {
            plan.setDescription(request.description().trim());
        }
        if (request.budgetLimit() != null) {
            plan.setBudgetLimit(request.budgetLimit().setScale(2, RoundingMode.HALF_UP));
        }

        ShoppingPlanEntity saved = planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(saved, itemRepository.findAllByPlanIdWithProduct(saved.getId()));
    }

    @Transactional
    public ShoppingPlanResponseDTO addItem(UUID userId, UUID planId, AddShoppingPlanItemRequestDTO request) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserIdForUpdate(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));

        if (!plan.getStatus().allowsRecalculation()) {
            throw new ShoppingPlanConflictException(
                    "Cannot add items to shopping plan in status: " + plan.getStatus());
        }
        if (itemRepository.existsByPlanIdAndProductId(plan.getId(), request.productId())) {
            throw new ShoppingPlanConflictException(
                    "Product is already in this shopping plan: " + request.productId());
        }

        ProductAndBestPrice productAndPrice = resolveProductAndBestPrice(request.productId());
        if (productAndPrice.product().isArchived()) {
            throw new ProductArchivedException("Cannot add archived product to shopping plan");
        }

        Instant now = clock.instant();
        int qty = request.quantity() != null ? request.quantity() : 1;
        BigDecimal targetPrice = request.targetPrice() != null
                ? request.targetPrice().setScale(2, RoundingMode.HALF_UP)
                : null;

        ShoppingPlanItemEntity item = ShoppingPlanItemEntity.builder()
                .id(UUID.randomUUID())
                .plan(plan)
                .product(productAndPrice.product())
                .status(ShoppingPlanItemStatus.PENDING_PRICE_DROP)
                .quantity(qty)
                .targetPrice(targetPrice)
                .currency("USD")
                .createdAt(now)
                .updatedAt(now)
                .build();

        evaluateAndUpdateItemSnapshot(item, productAndPrice.bestPrice(), now);
        itemRepository.saveAndFlush(item);

        List<ShoppingPlanItemEntity> items = itemRepository.findAllByPlanIdWithProduct(plan.getId());
        recomputePlanAggregates(plan, items);
        planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(plan, items);
    }

    @Transactional
    public ShoppingPlanResponseDTO markItemPurchased(UUID userId, UUID planId, UUID itemId) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserIdForUpdate(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));

        if (!plan.getStatus().allowsRecalculation()) {
            throw new ShoppingPlanConflictException(
                    "Cannot modify items on shopping plan in status: " + plan.getStatus());
        }

        ShoppingPlanItemEntity item = itemRepository.findByIdAndPlanIdAndUserId(itemId, planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan item not found: " + itemId));

        if (!item.getStatus().canTransitionTo(ShoppingPlanItemStatus.PURCHASED)) {
            throw new ShoppingPlanConflictException(
                    "Invalid item transition to PURCHASED from: " + item.getStatus());
        }

        Instant now = clock.instant();
        item.setStatus(ShoppingPlanItemStatus.PURCHASED);
        item.setPurchasedAt(now);
        item.setUpdatedAt(now);
        itemRepository.saveAndFlush(item);

        List<ShoppingPlanItemEntity> items = itemRepository.findAllByPlanIdWithProduct(plan.getId());
        resolveTerminalPlanStatus(plan, items);
        recomputePlanAggregates(plan, items);
        planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(plan, items);
    }

    @Transactional
    public ShoppingPlanResponseDTO removeItem(UUID userId, UUID planId, UUID itemId) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserIdForUpdate(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));

        if (!plan.getStatus().allowsRecalculation()) {
            throw new ShoppingPlanConflictException(
                    "Cannot modify items on shopping plan in status: " + plan.getStatus());
        }

        ShoppingPlanItemEntity item = itemRepository.findByIdAndPlanIdAndUserId(itemId, planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan item not found: " + itemId));

        if (!item.getStatus().canTransitionTo(ShoppingPlanItemStatus.REMOVED)) {
            throw new ShoppingPlanConflictException(
                    "Invalid item transition to REMOVED from: " + item.getStatus());
        }

        Instant now = clock.instant();
        item.setStatus(ShoppingPlanItemStatus.REMOVED);
        item.setRemovedAt(now);
        item.setUpdatedAt(now);
        itemRepository.saveAndFlush(item);

        List<ShoppingPlanItemEntity> items = itemRepository.findAllByPlanIdWithProduct(plan.getId());
        resolveTerminalPlanStatus(plan, items);
        recomputePlanAggregates(plan, items);
        planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(plan, items);
    }

    @Transactional
    public ShoppingPlanResponseDTO recalculatePlan(UUID userId, UUID planId) {
        ShoppingPlanEntity plan = planRepository.findByIdAndUserIdForUpdate(planId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Shopping plan not found: " + planId));

        if (!plan.getStatus().allowsRecalculation()) {
            throw new ShoppingPlanConflictException(
                    "Cannot recalculate shopping plan in status: " + plan.getStatus());
        }

        Instant now = clock.instant();
        List<ShoppingPlanItemEntity> items = itemRepository.findAllByPlanIdWithProduct(plan.getId());
        for (ShoppingPlanItemEntity item : items) {
            if (item.getStatus().isTerminal()) {
                continue; // PURCHASED and REMOVED items remain immutable
            }
            BigDecimal currentBest = resolveProductAndBestPrice(item.getProduct().getId()).bestPrice();
            evaluateAndUpdateItemSnapshot(item, currentBest, now);
            itemRepository.save(item);
        }

        recomputePlanAggregates(plan, items);
        plan.setLastRecalculatedAt(now);
        plan.setUpdatedAt(now);
        ShoppingPlanEntity saved = planRepository.saveAndFlush(plan);
        return ShoppingPlanResponseDTO.fromEntity(saved, items);
    }

    private void evaluateAndUpdateItemSnapshot(ShoppingPlanItemEntity item, BigDecimal currentBestPrice, Instant asOf) {
        UUID productId = item.getProduct().getId();
        BigDecimal resolvedCurrent = currentBestPrice != null
                ? currentBestPrice.setScale(2, RoundingMode.HALF_UP)
                : null;

        List<PriceObservationEntity> eligibleObs =
                observationRepository.findEligibleObservationsForProductAsOf(productId, asOf);
        int distinctDays = PriceSimulationEngine.countEligibleDistinctUtcDates(eligibleObs);
        PurchaseSignalGenerator.ForecastEligibility eligibility =
                PurchaseSignalGenerator.classifyForecastEligibility(distinctDays);

        BigDecimal predictedPrice = null;
        BigDecimal dropProbability = null;
        BigDecimal expectedSavings = null;
        String probCalStatus = null;

        if (eligibility != PurchaseSignalGenerator.ForecastEligibility.INSUFFICIENT_DATA) {
            HorizonEvaluationResult evalResult = ForecastEvaluationHarness.evaluateHorizon(
                    productId, null, DEFAULT_HORIZON_DAYS, eligibleObs, asOf);
            SimulationResult simResult = simulationEngine.simulate(evalResult);

            if (evalResult.currentPointForecast() != null) {
                predictedPrice = evalResult.currentPointForecast().setScale(2, RoundingMode.HALF_UP);
            }
            if (resolvedCurrent == null && evalResult.currentOriginPrice() != null) {
                resolvedCurrent = evalResult.currentOriginPrice().setScale(2, RoundingMode.HALF_UP);
            }
            if (simResult != null) {
                probCalStatus = simResult.probabilityCalibrationStatus() != null
                        ? simResult.probabilityCalibrationStatus().name()
                        : null;
                if (simResult.dropProbability() != null) {
                    dropProbability = simResult.dropProbability();
                }
                if (simResult.expectedSavings() != null) {
                    expectedSavings = simResult.expectedSavings();
                }
            }
        }

        PurchaseSignal timingSignal = null;
        if (priceAnalyticsService != null) {
            try {
                ProductAnalyticsResponseDTO analytics = priceAnalyticsService.getProductAnalytics(productId);
                if (analytics != null && analytics.getTimingDecision() != null) {
                    timingSignal = analytics.getTimingDecision().signal();
                } else if (analytics != null) {
                    timingSignal = analytics.getPurchaseSignal();
                }
            } catch (Exception ignored) {
                // Graceful abstention if legacy analytics is unavailable
            }
        }

        item.setSnapshotCurrentPrice(resolvedCurrent);
        item.setSnapshotPredictedPrice(predictedPrice);
        item.setDropProbability(dropProbability);
        item.setExpectedSavings(expectedSavings);
        item.setProbabilityCalibrationStatus(probCalStatus);
        item.setForecastEligibility(eligibility.name());
        item.setTimingSignal(timingSignal != null ? timingSignal.name() : null);

        boolean targetMet = item.getTargetPrice() != null
                && resolvedCurrent != null
                && resolvedCurrent.compareTo(item.getTargetPrice()) <= 0;
        boolean timingBuy = timingSignal == PurchaseSignal.BUY_NOW || timingSignal == PurchaseSignal.GOOD_TIME;

        ShoppingPlanItemStatus nextStatus = (targetMet || timingBuy)
                ? ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED
                : ShoppingPlanItemStatus.PENDING_PRICE_DROP;
        if (item.getStatus() != nextStatus && item.getStatus().canTransitionTo(nextStatus)) {
            item.setStatus(nextStatus);
        }
        item.setUpdatedAt(asOf);
    }

    private void resolveTerminalPlanStatus(ShoppingPlanEntity plan, List<ShoppingPlanItemEntity> items) {
        if (items == null || items.isEmpty()) {
            return; // Empty plans never auto-complete or auto-archive
        }
        boolean allTerminal = items.stream().allMatch(i -> i.getStatus().isTerminal());
        if (!allTerminal) {
            return;
        }
        boolean anyPurchased = items.stream().anyMatch(i -> i.getStatus() == ShoppingPlanItemStatus.PURCHASED);
        plan.setStatus(anyPurchased ? ShoppingPlanStatus.COMPLETED : ShoppingPlanStatus.ARCHIVED);
    }

    private void recomputePlanAggregates(ShoppingPlanEntity plan, List<ShoppingPlanItemEntity> items) {
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalSavings = BigDecimal.ZERO;
        boolean anyValidSavings = false;

        for (ShoppingPlanItemEntity item : items) {
            if (item.getStatus() == ShoppingPlanItemStatus.REMOVED) {
                continue;
            }
            BigDecimal qty = BigDecimal.valueOf(item.getQuantity() != null ? item.getQuantity() : 1);
            if (item.getSnapshotCurrentPrice() != null) {
                totalCost = totalCost.add(item.getSnapshotCurrentPrice().multiply(qty));
            }
            if (item.getExpectedSavings() != null) {
                totalSavings = totalSavings.add(item.getExpectedSavings().multiply(qty));
                anyValidSavings = true;
            }
        }

        plan.setTotalEstimatedCost(totalCost.setScale(2, RoundingMode.HALF_UP));
        plan.setTotalExpectedSavings(anyValidSavings ? totalSavings.setScale(2, RoundingMode.HALF_UP) : null);
    }

    private record ProductAndBestPrice(ProductEntity product, BigDecimal bestPrice) {}

    private ProductAndBestPrice resolveProductAndBestPrice(UUID productId) {
        Optional<Object[]> rawOpt = productRepository.findProductAndBestPrice(productId);
        if (rawOpt.isEmpty()) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        Object[] raw = rawOpt.get();
        if (raw.length > 0 && raw[0] instanceof Object[] nested) {
            return new ProductAndBestPrice((ProductEntity) nested[0], (BigDecimal) nested[1]);
        }
        return new ProductAndBestPrice((ProductEntity) raw[0], raw.length > 1 ? (BigDecimal) raw[1] : null);
    }
}
