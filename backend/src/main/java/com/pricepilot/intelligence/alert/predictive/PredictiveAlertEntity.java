package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.product.ProductEntity;
import com.pricepilot.user.UserEntity;
import com.pricepilot.watchlist.PriceWatchlistEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity for {@code predictive_alerts} (V1.25 / ADR-10).
 * Stores immutable forecast snapshot metadata alongside synchronized single-channel lifecycle status.
 */
@Entity
@Table(name = "predictive_alerts")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PredictiveAlertEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private ProductEntity product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "watchlist_id")
    private PriceWatchlistEntity watchlist;

    @Column(name = "horizon_days", nullable = false)
    private Integer horizonDays;

    @Column(name = "forecast_cycle_id", nullable = false, length = 64)
    private String forecastCycleId;

    @Column(name = "target_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal targetPrice;

    @Column(name = "current_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "predicted_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal predictedPrice;

    @Column(name = "timing_signal", nullable = false, length = 32)
    private String timingSignal;

    @Column(name = "forecast_eligibility", nullable = false, length = 32)
    private String forecastEligibility;

    @Column(name = "calibration_tier", nullable = false, length = 16)
    private String calibrationTier;

    @Column(name = "probability_calibration_status", nullable = false, length = 40)
    private String probabilityCalibrationStatus;

    @Column(name = "drop_probability", precision = 5, scale = 4)
    private BigDecimal dropProbability;

    @Column(name = "expected_savings", precision = 10, scale = 2)
    private BigDecimal expectedSavings;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    @Builder.Default
    private PredictiveAlertStatus status = PredictiveAlertStatus.PENDING;

    @Column(name = "read_at")
    private Instant readAt;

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
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    public boolean isRead() {
        return readAt != null;
    }

    public void markAsRead(Instant readAt) {
        if (this.readAt == null) {
            this.readAt = readAt != null ? readAt : Instant.now();
        }
    }
}
