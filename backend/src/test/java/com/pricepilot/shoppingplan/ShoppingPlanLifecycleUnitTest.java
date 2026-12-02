package com.pricepilot.shoppingplan;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.intelligence.analytics.PriceAnalyticsService;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.simulation.PriceSimulationEngine;
import com.pricepilot.user.UserEntity;
import com.pricepilot.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShoppingPlanLifecycleUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private ShoppingPlanRepository planRepository;
    @Mock
    private ShoppingPlanItemRepository itemRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private PriceObservationRepository observationRepository;
    @Mock
    private PriceAnalyticsService priceAnalyticsService;

    private PriceSimulationEngine simulationEngine;
    private ShoppingPlanService service;

    private UUID userId;
    private UserEntity user;

    @BeforeEach
    void setUp() {
        simulationEngine = new PriceSimulationEngine();
        service = new ShoppingPlanService(
                planRepository,
                itemRepository,
                userRepository,
                productRepository,
                observationRepository,
                simulationEngine,
                priceAnalyticsService,
                FIXED_CLOCK
        );
        userId = UUID.randomUUID();
        user = new UserEntity();
        user.setId(userId);
        user.setEmail("planner@pricepilot.test");
    }

    @Test
    void planStatusTransitionsFollowAdr11Matrix() {
        assertTrue(ShoppingPlanStatus.DRAFT.canTransitionTo(ShoppingPlanStatus.ACTIVE));
        assertTrue(ShoppingPlanStatus.DRAFT.canTransitionTo(ShoppingPlanStatus.ARCHIVED));
        assertFalse(ShoppingPlanStatus.DRAFT.canTransitionTo(ShoppingPlanStatus.PAUSED));
        assertFalse(ShoppingPlanStatus.DRAFT.canTransitionTo(ShoppingPlanStatus.COMPLETED));

        assertTrue(ShoppingPlanStatus.ACTIVE.canTransitionTo(ShoppingPlanStatus.PAUSED));
        assertTrue(ShoppingPlanStatus.ACTIVE.canTransitionTo(ShoppingPlanStatus.COMPLETED));
        assertTrue(ShoppingPlanStatus.ACTIVE.canTransitionTo(ShoppingPlanStatus.ARCHIVED));
        assertFalse(ShoppingPlanStatus.ACTIVE.canTransitionTo(ShoppingPlanStatus.DRAFT));

        assertTrue(ShoppingPlanStatus.PAUSED.canTransitionTo(ShoppingPlanStatus.ACTIVE));
        assertTrue(ShoppingPlanStatus.PAUSED.canTransitionTo(ShoppingPlanStatus.ARCHIVED));
        assertFalse(ShoppingPlanStatus.PAUSED.canTransitionTo(ShoppingPlanStatus.COMPLETED));
        assertFalse(ShoppingPlanStatus.PAUSED.canTransitionTo(ShoppingPlanStatus.DRAFT));

        assertTrue(ShoppingPlanStatus.COMPLETED.canTransitionTo(ShoppingPlanStatus.ARCHIVED));
        assertFalse(ShoppingPlanStatus.COMPLETED.canTransitionTo(ShoppingPlanStatus.ACTIVE));
        assertFalse(ShoppingPlanStatus.COMPLETED.canTransitionTo(ShoppingPlanStatus.PAUSED));

        for (ShoppingPlanStatus target : ShoppingPlanStatus.values()) {
            assertFalse(ShoppingPlanStatus.ARCHIVED.canTransitionTo(target));
        }

        assertTrue(ShoppingPlanStatus.DRAFT.allowsRecalculation());
        assertTrue(ShoppingPlanStatus.ACTIVE.allowsRecalculation());
        assertTrue(ShoppingPlanStatus.PAUSED.allowsRecalculation());
        assertFalse(ShoppingPlanStatus.COMPLETED.allowsRecalculation());
        assertFalse(ShoppingPlanStatus.ARCHIVED.allowsRecalculation());
    }

    @Test
    void itemStatusTransitionsFollowAdr11Matrix() {
        assertTrue(ShoppingPlanItemStatus.PENDING_PRICE_DROP.canTransitionTo(ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED));
        assertTrue(ShoppingPlanItemStatus.PENDING_PRICE_DROP.canTransitionTo(ShoppingPlanItemStatus.REMOVED));
        assertFalse(ShoppingPlanItemStatus.PENDING_PRICE_DROP.canTransitionTo(ShoppingPlanItemStatus.PURCHASED));

        assertTrue(ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED.canTransitionTo(ShoppingPlanItemStatus.PURCHASED));
        assertTrue(ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED.canTransitionTo(ShoppingPlanItemStatus.PENDING_PRICE_DROP));
        assertTrue(ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED.canTransitionTo(ShoppingPlanItemStatus.REMOVED));

        for (ShoppingPlanItemStatus target : ShoppingPlanItemStatus.values()) {
            assertFalse(ShoppingPlanItemStatus.PURCHASED.canTransitionTo(target));
            assertFalse(ShoppingPlanItemStatus.REMOVED.canTransitionTo(target));
        }
    }

    @Test
    void manualCompletionRejectedFromDraftAndPausedButAllowedFromActive() {
        UUID planId = UUID.randomUUID();
        ShoppingPlanEntity draftPlan = plan(planId, ShoppingPlanStatus.DRAFT);
        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(draftPlan));

        assertThrows(ShoppingPlanConflictException.class, () ->
                service.updatePlan(userId, planId, new UpdateShoppingPlanRequestDTO(null, null, null, ShoppingPlanStatus.COMPLETED)));

        draftPlan.setStatus(ShoppingPlanStatus.PAUSED);
        assertThrows(ShoppingPlanConflictException.class, () ->
                service.updatePlan(userId, planId, new UpdateShoppingPlanRequestDTO(null, null, null, ShoppingPlanStatus.COMPLETED)));

        draftPlan.setStatus(ShoppingPlanStatus.ACTIVE);
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of());
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        ShoppingPlanResponseDTO updated = service.updatePlan(
                userId, planId, new UpdateShoppingPlanRequestDTO(null, null, null, ShoppingPlanStatus.COMPLETED));
        assertEquals(ShoppingPlanStatus.COMPLETED, updated.status());
    }

    @Test
    void autoResolvesToCompletedWhenAllItemsPurchased() {
        UUID planId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        ShoppingPlanEntity plan = plan(planId, ShoppingPlanStatus.ACTIVE);
        ShoppingPlanItemEntity item = item(itemId, plan, product(UUID.randomUUID(), "Headphones"),
                ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED, 1, new BigDecimal("199.00"));
        item.setSnapshotCurrentPrice(new BigDecimal("195.00"));

        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(plan));
        when(itemRepository.findByIdAndPlanIdAndUserId(itemId, planId, userId)).thenReturn(Optional.of(item));
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of(item));
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        ShoppingPlanResponseDTO response = service.markItemPurchased(userId, planId, itemId);
        assertEquals(ShoppingPlanStatus.COMPLETED, response.status());
        assertEquals(ShoppingPlanItemStatus.PURCHASED, item.getStatus());
        assertEquals(NOW, item.getPurchasedAt());
    }

    @Test
    void autoResolvesToArchivedWhenAllItemsRemoved() {
        UUID planId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        ShoppingPlanEntity plan = plan(planId, ShoppingPlanStatus.ACTIVE);
        ShoppingPlanItemEntity item = item(itemId, plan, product(UUID.randomUUID(), "Monitor"),
                ShoppingPlanItemStatus.PENDING_PRICE_DROP, 1, new BigDecimal("250.00"));

        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(plan));
        when(itemRepository.findByIdAndPlanIdAndUserId(itemId, planId, userId)).thenReturn(Optional.of(item));
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of(item));
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        ShoppingPlanResponseDTO response = service.removeItem(userId, planId, itemId);
        assertEquals(ShoppingPlanStatus.ARCHIVED, response.status());
        assertEquals(ShoppingPlanItemStatus.REMOVED, item.getStatus());
        assertEquals(NOW, item.getRemovedAt());
    }

    @Test
    void autoResolvesToCompletedWhenMixedPurchasedAndRemoved() {
        UUID planId = UUID.randomUUID();
        UUID item1Id = UUID.randomUUID();
        UUID item2Id = UUID.randomUUID();
        ShoppingPlanEntity plan = plan(planId, ShoppingPlanStatus.ACTIVE);
        ShoppingPlanItemEntity purchased = item(item1Id, plan, product(UUID.randomUUID(), "Desk"),
                ShoppingPlanItemStatus.PURCHASED, 1, new BigDecimal("300.00"));
        ShoppingPlanItemEntity pending = item(item2Id, plan, product(UUID.randomUUID(), "Chair"),
                ShoppingPlanItemStatus.PENDING_PRICE_DROP, 1, new BigDecimal("200.00"));

        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(plan));
        when(itemRepository.findByIdAndPlanIdAndUserId(item2Id, planId, userId)).thenReturn(Optional.of(pending));
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of(purchased, pending));
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        ShoppingPlanResponseDTO response = service.removeItem(userId, planId, item2Id);
        assertEquals(ShoppingPlanStatus.COMPLETED, response.status());
    }

    @Test
    void partialPurchaseKeepsPlanActiveAndEmptyPlanStaysNonTerminal() {
        UUID planId = UUID.randomUUID();
        UUID item1Id = UUID.randomUUID();
        UUID item2Id = UUID.randomUUID();
        ShoppingPlanEntity plan = plan(planId, ShoppingPlanStatus.ACTIVE);
        ShoppingPlanItemEntity buyNow = item(item1Id, plan, product(UUID.randomUUID(), "Mouse"),
                ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED, 1, new BigDecimal("50.00"));
        ShoppingPlanItemEntity pending = item(item2Id, plan, product(UUID.randomUUID(), "Keyboard"),
                ShoppingPlanItemStatus.PENDING_PRICE_DROP, 1, new BigDecimal("100.00"));

        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(plan));
        when(itemRepository.findByIdAndPlanIdAndUserId(item1Id, planId, userId)).thenReturn(Optional.of(buyNow));
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of(buyNow, pending));
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        ShoppingPlanResponseDTO response = service.markItemPurchased(userId, planId, item1Id);
        assertEquals(ShoppingPlanStatus.ACTIVE, response.status());

        // Empty plan stays DRAFT on recalculate
        ShoppingPlanEntity emptyPlan = plan(planId, ShoppingPlanStatus.DRAFT);
        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(emptyPlan));
        when(itemRepository.findAllByPlanIdWithProduct(planId)).thenReturn(List.of());
        ShoppingPlanResponseDTO emptyRecalc = service.recalculatePlan(userId, planId);
        assertEquals(ShoppingPlanStatus.DRAFT, emptyRecalc.status());
        assertEquals(new BigDecimal("0.00"), emptyRecalc.totalEstimatedCost());
        assertNull(emptyRecalc.totalExpectedSavings());
    }

    @Test
    void recalculatePreservesTerminalItemsHandlesNullTargetAndInsufficientDataAndAggregatesTotals() {
        UUID planId = UUID.randomUUID();
        ShoppingPlanEntity plan = plan(planId, ShoppingPlanStatus.ACTIVE);

        UUID p1Id = UUID.randomUUID();
        UUID p2Id = UUID.randomUUID();
        UUID p3Id = UUID.randomUUID();
        UUID p4Id = UUID.randomUUID();

        ShoppingPlanItemEntity purchasedItem = item(UUID.randomUUID(), plan, product(p1Id, "Purchased Item"),
                ShoppingPlanItemStatus.PURCHASED, 2, new BigDecimal("90.00"));
        purchasedItem.setSnapshotCurrentPrice(new BigDecimal("85.00"));
        purchasedItem.setSnapshotPredictedPrice(new BigDecimal("82.00"));
        purchasedItem.setExpectedSavings(new BigDecimal("5.00"));
        purchasedItem.setTimingSignal("BUY_NOW");

        ShoppingPlanItemEntity removedItem = item(UUID.randomUUID(), plan, product(p2Id, "Removed Item"),
                ShoppingPlanItemStatus.REMOVED, 3, new BigDecimal("40.00"));
        removedItem.setSnapshotCurrentPrice(new BigDecimal("40.00"));
        removedItem.setExpectedSavings(new BigDecimal("10.00"));

        // Active item with null targetPrice -> analytics BUY_NOW
        ShoppingPlanItemEntity nullTargetItem = item(UUID.randomUUID(), plan, product(p3Id, "Null Target"),
                ShoppingPlanItemStatus.PENDING_PRICE_DROP, 2, null);

        // Active item with insufficient observations -> abstains
        ShoppingPlanItemEntity insufficientItem = item(UUID.randomUUID(), plan, product(p4Id, "Insufficient"),
                ShoppingPlanItemStatus.PENDING_PRICE_DROP, 1, new BigDecimal("120.00"));

        when(planRepository.findByIdAndUserIdForUpdate(planId, userId)).thenReturn(Optional.of(plan));
        when(itemRepository.findAllByPlanIdWithProduct(planId))
                .thenReturn(List.of(purchasedItem, removedItem, nullTargetItem, insufficientItem));
        when(planRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // p3 has best price 50.00 and BUY_NOW analytics
        when(productRepository.findProductAndBestPrice(p3Id))
                .thenReturn(Optional.of(new Object[]{nullTargetItem.getProduct(), new BigDecimal("50.00")}));
        when(observationRepository.findEligibleObservationsForProductAsOf(eq(p3Id), any()))
                .thenReturn(List.of(obs(p3Id, "55.00", 2), obs(p3Id, "50.00", 1)));
        when(priceAnalyticsService.getProductAnalytics(p3Id))
                .thenReturn(ProductAnalyticsResponseDTO.builder()
                        .productId(p3Id)
                        .currentPrice(new BigDecimal("50.00"))
                        .purchaseSignal(PurchaseSignal.BUY_NOW)
                        .build());

        // p4 has best price 150.00 but only 1 observation -> insufficient data
        when(productRepository.findProductAndBestPrice(p4Id))
                .thenReturn(Optional.of(new Object[]{insufficientItem.getProduct(), new BigDecimal("150.00")}));
        when(observationRepository.findEligibleObservationsForProductAsOf(eq(p4Id), any()))
                .thenReturn(List.of(obs(p4Id, "150.00", 1)));

        ShoppingPlanResponseDTO result = service.recalculatePlan(userId, planId);

        // Terminal items untouched
        assertEquals(ShoppingPlanItemStatus.PURCHASED, purchasedItem.getStatus());
        assertEquals(new BigDecimal("85.00"), purchasedItem.getSnapshotCurrentPrice());
        assertEquals(ShoppingPlanItemStatus.REMOVED, removedItem.getStatus());
        assertEquals(new BigDecimal("40.00"), removedItem.getSnapshotCurrentPrice());

        // Null-target item transitioned to BUY_NOW_RECOMMENDED
        assertEquals(ShoppingPlanItemStatus.BUY_NOW_RECOMMENDED, nullTargetItem.getStatus());
        assertEquals(new BigDecimal("50.00"), nullTargetItem.getSnapshotCurrentPrice());
        assertEquals("BUY_NOW", nullTargetItem.getTimingSignal());

        // Insufficient-data item abstained
        assertEquals(ShoppingPlanItemStatus.PENDING_PRICE_DROP, insufficientItem.getStatus());
        assertEquals("INSUFFICIENT_DATA", insufficientItem.getForecastEligibility());
        assertNull(insufficientItem.getSnapshotPredictedPrice());
        assertNull(insufficientItem.getExpectedSavings());

        // Aggregate cost: purchased (2 * 85 = 170) + nullTarget (2 * 50 = 100) + insufficient (1 * 150 = 150) = 420.00
        // Removed item (3 * 40) MUST be excluded!
        assertEquals(new BigDecimal("420.00"), result.totalEstimatedCost());
        // Aggregate savings: purchased (2 * 5 = 10); nullTarget has only 2 obs so WU-07 abstains on savings
        assertEquals(new BigDecimal("10.00"), result.totalExpectedSavings());
        assertEquals(NOW, result.lastRecalculatedAt());
    }

    private ShoppingPlanEntity plan(UUID id, ShoppingPlanStatus status) {
        return ShoppingPlanEntity.builder()
                .id(id)
                .user(user)
                .name("Tech Upgrade")
                .status(status)
                .currency("USD")
                .totalEstimatedCost(new BigDecimal("0.00"))
                .createdAt(NOW.minusSeconds(3600))
                .updatedAt(NOW.minusSeconds(3600))
                .build();
    }

    private ProductEntity product(UUID id, String name) {
        ProductEntity p = new ProductEntity();
        p.setId(id);
        p.setName(name);
        p.setCategory("Electronics");
        p.setArchived(false);
        return p;
    }

    private ShoppingPlanItemEntity item(UUID id, ShoppingPlanEntity plan, ProductEntity product,
                                        ShoppingPlanItemStatus status, int quantity, BigDecimal targetPrice) {
        return ShoppingPlanItemEntity.builder()
                .id(id)
                .plan(plan)
                .product(product)
                .status(status)
                .quantity(quantity)
                .targetPrice(targetPrice)
                .currency("USD")
                .createdAt(NOW.minusSeconds(1800))
                .updatedAt(NOW.minusSeconds(1800))
                .build();
    }

    private PriceObservationEntity obs(UUID productId, String price, int daysAgo) {
        ProductEntity p = new ProductEntity();
        p.setId(productId);
        Instant observedAt = NOW.minusSeconds(daysAgo * 86400L);
        return PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .product(p)
                .providerId("test-provider")
                .sourceIdentifier("src")
                .rawPrice(new BigDecimal(price))
                .rawCurrency("USD")
                .canonicalPrice(new BigDecimal(price))
                .canonicalCurrency("USD")
                .exchangeRate(BigDecimal.ONE)
                .exchangeRateSource("IDENTITY")
                .exchangeRateTimestamp(observedAt)
                .observedAt(observedAt)
                .provenanceType("LIVE")
                .verificationStatus("VERIFIED")
                .idempotencyKey(UUID.randomUUID().toString().replace("-", "") + "0".repeat(32))
                .createdAt(NOW)
                .build();
    }
}
