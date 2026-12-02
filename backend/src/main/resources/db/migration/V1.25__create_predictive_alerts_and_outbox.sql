-- PricePilot v1.4 — Flyway Migration V1.25
-- Title: Context-Aware Predictive Alerts & Transactional Outbox State Machine (WU-08 / ADR-10)

CREATE TABLE predictive_alerts (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    watchlist_id UUID REFERENCES price_watchlists(id) ON DELETE SET NULL,
    horizon_days INTEGER NOT NULL,
    forecast_cycle_id VARCHAR(64) NOT NULL,
    target_price NUMERIC(10, 2) NOT NULL,
    current_price NUMERIC(10, 2) NOT NULL,
    predicted_price NUMERIC(10, 2) NOT NULL,
    timing_signal VARCHAR(32) NOT NULL,
    forecast_eligibility VARCHAR(32) NOT NULL,
    calibration_tier VARCHAR(16) NOT NULL,
    probability_calibration_status VARCHAR(40) NOT NULL,
    drop_probability NUMERIC(5, 4),
    expected_savings NUMERIC(10, 2),
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    read_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_predictive_alerts_horizon
        CHECK (horizon_days IN (7, 14, 30)),
    CONSTRAINT chk_predictive_alerts_target_price
        CHECK (target_price > 0),
    CONSTRAINT chk_predictive_alerts_prices
        CHECK (current_price >= 0 AND predicted_price >= 0),
    CONSTRAINT chk_predictive_alerts_status
        CHECK (status IN ('PENDING', 'DELIVERING', 'DELIVERED', 'SUPERSEDED', 'EXPIRED', 'FAILED')),
    CONSTRAINT uq_predictive_alerts_cycle
        UNIQUE (user_id, product_id, horizon_days, forecast_cycle_id)
);

CREATE INDEX idx_predictive_alerts_user_created
    ON predictive_alerts (user_id, created_at DESC);

CREATE INDEX idx_predictive_alerts_product_active
    ON predictive_alerts (product_id, status);

CREATE TABLE predictive_alert_outbox (
    id UUID PRIMARY KEY,
    alert_id UUID NOT NULL REFERENCES predictive_alerts(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel VARCHAR(32) NOT NULL,
    forecast_cycle_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL UNIQUE,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    scheduled_for TIMESTAMP WITH TIME ZONE,
    leased_until TIMESTAMP WITH TIME ZONE,
    last_http_status INTEGER,
    failure_reason VARCHAR(64),
    payload_json JSONB NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_predictive_outbox_status
        CHECK (status IN ('PENDING', 'DELIVERING', 'DELIVERED', 'SUPERSEDED', 'EXPIRED', 'FAILED')),
    CONSTRAINT chk_predictive_outbox_attempts
        CHECK (attempt_count >= 0 AND attempt_count <= 3)
);

CREATE INDEX idx_predictive_outbox_pending_due
    ON predictive_alert_outbox (created_at ASC)
    WHERE status = 'PENDING';

CREATE INDEX idx_predictive_outbox_delivering_lease
    ON predictive_alert_outbox (leased_until ASC)
    WHERE status = 'DELIVERING';
