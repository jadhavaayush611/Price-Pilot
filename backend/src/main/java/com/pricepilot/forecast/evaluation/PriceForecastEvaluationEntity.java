package com.pricepilot.forecast.evaluation;

import com.pricepilot.product.ProductEntity;
import com.pricepilot.seller.SellerEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity persisting reproducible walk-forward evaluation & calibration audit records (V1.23).
 */
@Entity
@Table(name = "price_forecast_evaluations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PriceForecastEvaluationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "evaluation_run_id", nullable = false)
    private UUID evaluationRunId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private ProductEntity product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id")
    private SellerEntity seller;

    @Column(name = "horizon_days", nullable = false)
    private Integer horizonDays;

    @Column(name = "selected_model", nullable = false, length = 32)
    private String selectedModel;

    @Column(name = "model_alpha", precision = 6, scale = 4)
    private BigDecimal modelAlpha;

    @Column(name = "model_beta", precision = 6, scale = 4)
    private BigDecimal modelBeta;

    @Column(name = "calibration_tier", nullable = false, length = 16)
    private String calibrationTier;

    @Column(name = "calibration_status", nullable = false, length = 64)
    private String calibrationStatus;

    @Column(name = "interval_coverage_status", nullable = false, length = 64)
    private String intervalCoverageStatus;

    @Column(name = "probability_calibration_status", nullable = false, length = 64)
    private String probabilityCalibrationStatus;

    @Column(name = "distribution_shift_status", length = 64)
    private String distributionShiftStatus;

    @Column(name = "training_distinct_days", nullable = false)
    private Integer trainingDistinctDays;

    @Column(name = "calibration_sample_count", nullable = false)
    private Integer calibrationSampleCount;

    @Column(name = "evaluation_sample_count", nullable = false)
    private Integer evaluationSampleCount;

    @Column(name = "holt_mae", precision = 12, scale = 4)
    private BigDecimal holtMae;

    @Column(name = "naive_drift_mae", precision = 12, scale = 4)
    private BigDecimal naiveDriftMae;

    @Column(name = "benchmark_test_points", nullable = false)
    private Integer benchmarkTestPoints;

    @Column(name = "fallback_reason", length = 128)
    private String fallbackReason;

    @Column(name = "current_origin_price_usd", precision = 12, scale = 2)
    private BigDecimal currentOriginPriceUsd;

    @Column(name = "current_point_forecast_usd", precision = 12, scale = 2)
    private BigDecimal currentPointForecastUsd;

    @Column(name = "interval_80_lower_usd", precision = 12, scale = 2)
    private BigDecimal interval80LowerUsd;

    @Column(name = "interval_80_upper_usd", precision = 12, scale = 2)
    private BigDecimal interval80UpperUsd;

    @Column(name = "interval_95_lower_usd", precision = 12, scale = 2)
    private BigDecimal interval95LowerUsd;

    @Column(name = "interval_95_upper_usd", precision = 12, scale = 2)
    private BigDecimal interval95UpperUsd;

    @Column(name = "observed_coverage_80", precision = 6, scale = 4)
    private BigDecimal observedCoverage80;

    @Column(name = "observed_coverage_95", precision = 6, scale = 4)
    private BigDecimal observedCoverage95;

    @Column(name = "drop_probability", precision = 6, scale = 4)
    private BigDecimal dropProbability;

    @Column(name = "brier_score", precision = 8, scale = 6)
    private BigDecimal brierScore;

    @Column(name = "brier_climatology", precision = 8, scale = 6)
    private BigDecimal brierClimatology;

    @Column(name = "brier_skill_score", precision = 8, scale = 6)
    private BigDecimal brierSkillScore;

    @Column(name = "expected_calibration_error", precision = 8, scale = 6)
    private BigDecimal expectedCalibrationError;

    @Column(name = "bin_populations_json", nullable = false, columnDefinition = "TEXT")
    private String binPopulationsJson;

    @Column(name = "gate_outcomes_json", nullable = false, columnDefinition = "TEXT")
    private String gateOutcomesJson;

    @Column(name = "evidence_provenance_policy", nullable = false, length = 64)
    @Builder.Default
    private String evidenceProvenancePolicy = "ADR17_VERIFIED_NON_SIMULATED";

    @Column(name = "is_test_fixture", nullable = false)
    @Builder.Default
    private boolean testFixture = false;

    @Column(name = "algorithm_version", nullable = false, length = 32)
    private String algorithmVersion;

    @Column(name = "as_of_timestamp", nullable = false)
    private Instant asOfTimestamp;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
