-- PricePilot v1.4 — Flyway Migration V1.23
-- Title: Walk-Forward Forecast Evaluations & Calibration Audit Table (WU-05 / ADR-05)
-- Note: V1.24 is reserved for WU-06 (shopping_events).

CREATE TABLE price_forecast_evaluations (
    id UUID PRIMARY KEY,
    evaluation_run_id UUID NOT NULL,
    product_id UUID NOT NULL,
    seller_id UUID,
    horizon_days INTEGER NOT NULL,
    selected_model VARCHAR(32) NOT NULL,
    model_alpha NUMERIC(6, 4),
    model_beta NUMERIC(6, 4),
    calibration_tier VARCHAR(16) NOT NULL,
    calibration_status VARCHAR(64) NOT NULL,
    interval_coverage_status VARCHAR(64) NOT NULL,
    probability_calibration_status VARCHAR(64) NOT NULL,
    distribution_shift_status VARCHAR(64),
    training_distinct_days INTEGER NOT NULL,
    calibration_sample_count INTEGER NOT NULL,
    evaluation_sample_count INTEGER NOT NULL,
    holt_mae NUMERIC(12, 4),
    naive_drift_mae NUMERIC(12, 4),
    benchmark_test_points INTEGER NOT NULL,
    fallback_reason VARCHAR(128),
    current_origin_price_usd NUMERIC(12, 2),
    current_point_forecast_usd NUMERIC(12, 2),
    interval_80_lower_usd NUMERIC(12, 2),
    interval_80_upper_usd NUMERIC(12, 2),
    interval_95_lower_usd NUMERIC(12, 2),
    interval_95_upper_usd NUMERIC(12, 2),
    observed_coverage_80 NUMERIC(6, 4),
    observed_coverage_95 NUMERIC(6, 4),
    drop_probability NUMERIC(6, 4),
    brier_score NUMERIC(8, 6),
    brier_climatology NUMERIC(8, 6),
    brier_skill_score NUMERIC(8, 6),
    expected_calibration_error NUMERIC(8, 6),
    bin_populations_json TEXT NOT NULL,
    gate_outcomes_json TEXT NOT NULL,
    evidence_provenance_policy VARCHAR(64) NOT NULL DEFAULT 'ADR17_VERIFIED_NON_SIMULATED',
    is_test_fixture BOOLEAN NOT NULL DEFAULT FALSE,
    algorithm_version VARCHAR(32) NOT NULL,
    as_of_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_forecast_eval_product
        FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    CONSTRAINT fk_forecast_eval_seller
        FOREIGN KEY (seller_id) REFERENCES sellers(id) ON DELETE SET NULL,

    CONSTRAINT chk_forecast_eval_horizon
        CHECK (horizon_days IN (7, 14, 30)),
    CONSTRAINT chk_forecast_eval_model
        CHECK (selected_model IN ('NAIVE_DRIFT', 'SES', 'HOLT')),
    CONSTRAINT chk_forecast_eval_tier
        CHECK (calibration_tier IN ('TIER_1', 'TIER_2', 'TIER_3')),
    CONSTRAINT chk_forecast_eval_counts
        CHECK (training_distinct_days >= 0 AND calibration_sample_count >= 0 AND evaluation_sample_count >= 0 AND benchmark_test_points >= 0),
    CONSTRAINT chk_forecast_eval_drop_prob
        CHECK (drop_probability IS NULL OR (drop_probability >= 0 AND drop_probability <= 1))
);

CREATE UNIQUE INDEX uq_forecast_eval_run_seller
    ON price_forecast_evaluations (evaluation_run_id, product_id, seller_id, horizon_days)
    WHERE seller_id IS NOT NULL;

CREATE UNIQUE INDEX uq_forecast_eval_run_product_wide
    ON price_forecast_evaluations (evaluation_run_id, product_id, horizon_days)
    WHERE seller_id IS NULL;

CREATE INDEX idx_forecast_eval_product_horizon_created
    ON price_forecast_evaluations (product_id, horizon_days, created_at DESC);
