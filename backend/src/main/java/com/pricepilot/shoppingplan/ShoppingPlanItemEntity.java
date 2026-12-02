package com.pricepilot.shoppingplan;

import com.pricepilot.product.ProductEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity for {@code shopping_plan_items} (V1.26 / ADR-11).
 * Inherits user ownership from its parent {@link ShoppingPlanEntity}.
 */
@Entity
@Table(name = "shopping_plan_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShoppingPlanItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private ShoppingPlanEntity plan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private ProductEntity product;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private ShoppingPlanItemStatus status = ShoppingPlanItemStatus.PENDING_PRICE_DROP;

    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private Integer quantity = 1;

    @Column(name = "target_price", precision = 10, scale = 2)
    private BigDecimal targetPrice;

    @Column(name = "snapshot_current_price", precision = 10, scale = 2)
    private BigDecimal snapshotCurrentPrice;

    @Column(name = "snapshot_predicted_price", precision = 10, scale = 2)
    private BigDecimal snapshotPredictedPrice;

    @Column(name = "expected_savings", precision = 10, scale = 2)
    private BigDecimal expectedSavings;

    @Column(name = "drop_probability", precision = 5, scale = 4)
    private BigDecimal dropProbability;

    @Column(name = "timing_signal", length = 32)
    private String timingSignal;

    @Column(name = "probability_calibration_status", length = 40)
    private String probabilityCalibrationStatus;

    @Column(name = "forecast_eligibility", length = 32)
    private String forecastEligibility;

    @Column(name = "currency", nullable = false, length = 3)
    @Builder.Default
    private String currency = "USD";

    @Column(name = "purchased_at")
    private Instant purchasedAt;

    @Column(name = "removed_at")
    private Instant removedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (currency == null || currency.isBlank()) {
            currency = "USD";
        } else if (!"USD".equals(currency)) {
            throw new IllegalArgumentException("ShoppingPlanItemEntity currency must be strictly 'USD'");
        }
        if (quantity == null || quantity < 1) {
            throw new IllegalArgumentException("quantity must be >= 1");
        }
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }
}
