package com.pricepilot.shoppingplan;

import com.pricepilot.user.UserEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity for {@code shopping_plans} (V1.26 / ADR-11).
 * Persists canonical USD monetary aggregates only.
 */
@Entity
@Table(name = "shopping_plans")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShoppingPlanEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    @Builder.Default
    private ShoppingPlanStatus status = ShoppingPlanStatus.DRAFT;

    @Column(name = "budget_limit", precision = 10, scale = 2)
    private BigDecimal budgetLimit;

    @Column(name = "currency", nullable = false, length = 3)
    @Builder.Default
    private String currency = "USD";

    @Column(name = "total_estimated_cost", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalEstimatedCost = new BigDecimal("0.00");

    @Column(name = "total_expected_savings", precision = 12, scale = 2)
    private BigDecimal totalExpectedSavings;

    @Column(name = "last_recalculated_at")
    private Instant lastRecalculatedAt;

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
            throw new IllegalArgumentException("ShoppingPlanEntity currency must be strictly 'USD'");
        }
        if (totalEstimatedCost == null) {
            totalEstimatedCost = new BigDecimal("0.00");
        }
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }
}
