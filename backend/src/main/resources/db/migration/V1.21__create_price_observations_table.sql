-- ====================================================================
-- PricePilot v1.4 — Flyway Migration V1.21
-- Title: Canonical Price Observation Storage Model
-- Specifications: 
--   - ADR-01: Canonical Price Observation Storage Model (Flyway V1.21)
--   - ADR-02: Dual-Currency Representation & Conversion Auditability
--   - ADR-03: Orthogonal Provenance, Verification, and Freshness Taxonomy
--   - ADR-17: Simulated Data Backend Isolation Policy
-- Target Database: PostgreSQL 14, 15, 16, 17+
-- ====================================================================

CREATE TABLE price_observations (
    id UUID PRIMARY KEY,
    product_id UUID NOT NULL,
    seller_id UUID,
    provider_id VARCHAR(50) NOT NULL,
    source_identifier VARCHAR(100) NOT NULL,
    raw_price NUMERIC(10, 2) NOT NULL,
    raw_currency VARCHAR(3) NOT NULL,
    canonical_price NUMERIC(10, 2) NOT NULL,
    canonical_currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    exchange_rate NUMERIC(12, 6) NOT NULL,
    exchange_rate_source VARCHAR(50) NOT NULL,
    exchange_rate_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    provenance_type VARCHAR(30) NOT NULL,
    verification_status VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT date_trunc('second', CURRENT_TIMESTAMP),

    -- Foreign Key Constraints
    CONSTRAINT fk_price_observations_product 
        FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    CONSTRAINT fk_price_observations_seller 
        FOREIGN KEY (seller_id) REFERENCES sellers(id) ON DELETE SET NULL,

    -- Unique Idempotency Key Constraint
    CONSTRAINT uq_price_observations_idempotency_key 
        UNIQUE (idempotency_key),

    -- Database-boundary second-level timestamp precision enforcement (ADR-01)
    -- Enforces true second truncation and rejects un-truncated sub-second fractional inputs
    CONSTRAINT chk_price_obs_observed_at_sec 
        CHECK (date_trunc('second', observed_at) = observed_at),
    CONSTRAINT chk_price_obs_rate_timestamp_sec 
        CHECK (date_trunc('second', exchange_rate_timestamp) = exchange_rate_timestamp),
    CONSTRAINT chk_price_obs_created_at_sec 
        CHECK (date_trunc('second', created_at) = created_at),

    -- Domain & Monetary Invariant Check Constraints (ADR-01, ADR-02, ADR-03)
    CONSTRAINT chk_price_obs_raw_price 
        CHECK (raw_price >= 0),
    CONSTRAINT chk_price_obs_canonical_price 
        CHECK (canonical_price >= 0),
    CONSTRAINT chk_price_obs_exchange_rate 
        CHECK (exchange_rate > 0),
    CONSTRAINT chk_price_obs_raw_currency 
        CHECK (raw_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_price_obs_canonical_currency 
        CHECK (canonical_currency = 'USD'),
    CONSTRAINT chk_price_obs_provenance 
        CHECK (provenance_type IN ('LIVE', 'OFFLINE_SNAPSHOT', 'SIMULATED')),
    CONSTRAINT chk_price_obs_verification 
        CHECK (verification_status IN ('VERIFIED', 'UNVERIFIED'))
);

-- ====================================================================
-- Future Timestamp Prevention Trigger (ADR-01 & ADR-03 Database-Boundary Enforcement)
-- Rejects any observation with observed_at > CURRENT_TIMESTAMP on INSERT or UPDATE.
-- Comparing TIMESTAMPTZ values ensures timezone-invariant UTC instant comparison.
-- ====================================================================

CREATE OR REPLACE FUNCTION trg_price_observations_prevent_future_observed_at()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.observed_at > CURRENT_TIMESTAMP THEN
        RAISE EXCEPTION 'Price observation observed_at cannot be in the future (observed_at: %, current_db_time: %)', 
            NEW.observed_at, CURRENT_TIMESTAMP
            USING ERRCODE = 'check_violation'; -- 23514
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_price_observations_future_guard ON price_observations;
CREATE TRIGGER trg_price_observations_future_guard
BEFORE INSERT OR UPDATE OF observed_at ON price_observations
FOR EACH ROW
EXECUTE FUNCTION trg_price_observations_prevent_future_observed_at();

-- ====================================================================
-- Approved 6-Field Partial Unique Indexes (ADR-01 Complete Observation Identity)
-- Complete tuple: (product_id, [seller_id], provider_id, observed_at, raw_price, raw_currency)
-- Segments nullable sellers cleanly to prevent NULL index collision or nil sentinel UUID degradation.
-- Fail-fast without IF NOT EXISTS to prevent masking incompatible pre-existing indexes.
-- ====================================================================

-- 1. Partial Unique Index for Observations WITH an identified seller
CREATE UNIQUE INDEX uq_price_observations_seller_provider 
    ON price_observations (product_id, seller_id, provider_id, observed_at, raw_price, raw_currency) 
    WHERE seller_id IS NOT NULL;

-- 2. Partial Unique Index for Observations WITHOUT a seller (e.g. direct brand quotes or null sellers)
CREATE UNIQUE INDEX uq_price_observations_null_seller_provider 
    ON price_observations (product_id, provider_id, observed_at, raw_price, raw_currency) 
    WHERE seller_id IS NULL;

-- ====================================================================
-- Analytical & Operational Performance Indexes
-- ====================================================================

-- Query index for time-series extraction ordered by time
CREATE INDEX idx_price_observations_product_observed 
    ON price_observations (product_id, observed_at DESC);

-- Query index for ADR-17 eligible observations (excluding simulated, requiring verified)
CREATE INDEX idx_price_observations_product_eligible 
    ON price_observations (product_id, observed_at DESC)
    WHERE provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED';
