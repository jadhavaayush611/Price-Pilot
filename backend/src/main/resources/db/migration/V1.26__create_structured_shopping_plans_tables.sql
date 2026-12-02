-- PricePilot v1.4 — Flyway Migration V1.26
-- Title: Structured Shopping Plans & Items Relational Schema (WU-09 / ADR-11)

CREATE TABLE shopping_plans (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(160) NOT NULL,
    description TEXT,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    budget_limit NUMERIC(10, 2),
    currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    total_estimated_cost NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    total_expected_savings NUMERIC(12, 2),
    last_recalculated_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_shopping_plans_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ARCHIVED', 'COMPLETED')),
    CONSTRAINT chk_shopping_plans_budget_limit
        CHECK (budget_limit IS NULL OR budget_limit > 0),
    CONSTRAINT chk_shopping_plans_currency
        CHECK (currency = 'USD'),
    CONSTRAINT chk_shopping_plans_estimated_cost
        CHECK (total_estimated_cost >= 0),
    CONSTRAINT chk_shopping_plans_expected_savings
        CHECK (total_expected_savings IS NULL OR total_expected_savings >= 0)
);

CREATE INDEX idx_shopping_plans_user_updated
    ON shopping_plans (user_id, updated_at DESC);

CREATE TABLE shopping_plan_items (
    id UUID PRIMARY KEY,
    plan_id UUID NOT NULL REFERENCES shopping_plans(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_PRICE_DROP',
    quantity INTEGER NOT NULL DEFAULT 1,
    target_price NUMERIC(10, 2),
    snapshot_current_price NUMERIC(10, 2),
    snapshot_predicted_price NUMERIC(10, 2),
    expected_savings NUMERIC(10, 2),
    drop_probability NUMERIC(5, 4),
    timing_signal VARCHAR(32),
    probability_calibration_status VARCHAR(40),
    forecast_eligibility VARCHAR(32),
    currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    purchased_at TIMESTAMP WITH TIME ZONE,
    removed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_shopping_plan_items_status
        CHECK (status IN ('PENDING_PRICE_DROP', 'BUY_NOW_RECOMMENDED', 'PURCHASED', 'REMOVED')),
    CONSTRAINT chk_shopping_plan_items_quantity
        CHECK (quantity >= 1),
    CONSTRAINT chk_shopping_plan_items_target_price
        CHECK (target_price IS NULL OR target_price > 0),
    CONSTRAINT chk_shopping_plan_items_current_price
        CHECK (snapshot_current_price IS NULL OR snapshot_current_price >= 0),
    CONSTRAINT chk_shopping_plan_items_predicted_price
        CHECK (snapshot_predicted_price IS NULL OR snapshot_predicted_price >= 0),
    CONSTRAINT chk_shopping_plan_items_expected_savings
        CHECK (expected_savings IS NULL OR expected_savings >= 0),
    CONSTRAINT chk_shopping_plan_items_drop_probability
        CHECK (drop_probability IS NULL OR (drop_probability >= 0 AND drop_probability <= 1)),
    CONSTRAINT chk_shopping_plan_items_currency
        CHECK (currency = 'USD'),
    CONSTRAINT uq_shopping_plan_items_plan_product
        UNIQUE (plan_id, product_id)
);

CREATE INDEX idx_shopping_plan_items_plan_created
    ON shopping_plan_items (plan_id, created_at ASC);
