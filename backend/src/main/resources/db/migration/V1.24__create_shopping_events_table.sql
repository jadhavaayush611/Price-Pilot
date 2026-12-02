-- PricePilot v1.4 — Flyway Migration V1.24
-- Title: Factual Shopping Event Calendar Table & Curated Static Seed (WU-06 / ADR-07)

CREATE TABLE shopping_events (
    id UUID PRIMARY KEY,
    event_key VARCHAR(128) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    region VARCHAR(16) NOT NULL,
    occurrence_year INTEGER NOT NULL,
    start_time_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    end_time_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    target_categories JSONB NOT NULL,
    provenance_type VARCHAR(32) NOT NULL DEFAULT 'CURATED_STATIC',
    verification_status VARCHAR(32) NOT NULL DEFAULT 'VERIFIED',
    source_identifier VARCHAR(128) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_shopping_events_type
        CHECK (event_type IN ('RETAIL_SALE', 'HOLIDAY', 'SEASONAL')),
    CONSTRAINT chk_shopping_events_region
        CHECK (region IN ('US', 'IN', 'GLOBAL')),
    CONSTRAINT chk_shopping_events_year
        CHECK (occurrence_year >= 2000 AND occurrence_year <= 2100),
    CONSTRAINT chk_shopping_events_window
        CHECK (end_time_utc > start_time_utc),
    CONSTRAINT chk_shopping_events_categories_array
        CHECK (jsonb_typeof(target_categories) = 'array' AND jsonb_array_length(target_categories) > 0),
    CONSTRAINT chk_shopping_events_provenance
        CHECK (provenance_type = 'CURATED_STATIC'),
    CONSTRAINT chk_shopping_events_verification
        CHECK (verification_status IN ('VERIFIED', 'UNVERIFIED'))
);

CREATE INDEX idx_shopping_events_region_window
    ON shopping_events (region, start_time_utc, end_time_utc);

CREATE INDEX idx_shopping_events_window
    ON shopping_events (start_time_utc, end_time_utc);

-- Deterministic, idempotent curated static event seed (factual calendar entries only).
INSERT INTO shopping_events (
    id, event_key, name, event_type, region, occurrence_year,
    start_time_utc, end_time_utc, timezone, target_categories,
    provenance_type, verification_status, source_identifier, created_at, updated_at
) VALUES
    -- United States (America/New_York EST = UTC-5 in late Nov/early Dec)
    ('a1000001-0000-4000-8000-000000002024', 'us-thanksgiving-2024', 'Thanksgiving', 'HOLIDAY', 'US', 2024,
     '2024-11-28T05:00:00Z', '2024-11-29T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-federal-calendar-2024', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000002-0000-4000-8000-000000002024', 'us-black-friday-2024', 'Black Friday', 'RETAIL_SALE', 'US', 2024,
     '2024-11-29T05:00:00Z', '2024-11-30T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2024', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000003-0000-4000-8000-000000002024', 'us-cyber-monday-2024', 'Cyber Monday', 'RETAIL_SALE', 'US', 2024,
     '2024-12-02T05:00:00Z', '2024-12-03T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2024', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    ('a1000001-0000-4000-8000-000000002025', 'us-thanksgiving-2025', 'Thanksgiving', 'HOLIDAY', 'US', 2025,
     '2025-11-27T05:00:00Z', '2025-11-28T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-federal-calendar-2025', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000002-0000-4000-8000-000000002025', 'us-black-friday-2025', 'Black Friday', 'RETAIL_SALE', 'US', 2025,
     '2025-11-28T05:00:00Z', '2025-11-29T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2025', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000003-0000-4000-8000-000000002025', 'us-cyber-monday-2025', 'Cyber Monday', 'RETAIL_SALE', 'US', 2025,
     '2025-12-01T05:00:00Z', '2025-12-02T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2025', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    ('a1000001-0000-4000-8000-000000002026', 'us-thanksgiving-2026', 'Thanksgiving', 'HOLIDAY', 'US', 2026,
     '2026-11-26T05:00:00Z', '2026-11-27T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-federal-calendar-2026', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000002-0000-4000-8000-000000002026', 'us-black-friday-2026', 'Black Friday', 'RETAIL_SALE', 'US', 2026,
     '2026-11-27T05:00:00Z', '2026-11-28T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2026', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('a1000003-0000-4000-8000-000000002026', 'us-cyber-monday-2026', 'Cyber Monday', 'RETAIL_SALE', 'US', 2026,
     '2026-11-30T05:00:00Z', '2026-12-01T04:59:59Z', 'America/New_York',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-us-retail-calendar-2026', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- India (Asia/Kolkata IST = UTC+05:30)
    ('b1000001-0000-4000-8000-000000002024', 'in-diwali-2024', 'Diwali', 'HOLIDAY', 'IN', 2024,
     '2024-10-30T18:30:00Z', '2024-10-31T18:29:59Z', 'Asia/Kolkata',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-in-gazetted-calendar-2024', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('b1000002-0000-4000-8000-000000002024', 'in-great-indian-festival-2024', 'Great Indian Festival', 'RETAIL_SALE', 'IN', 2024,
     '2024-09-26T18:30:00Z', '2024-10-29T18:29:59Z', 'Asia/Kolkata',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-in-retail-archive-2024', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('b1000001-0000-4000-8000-000000002025', 'in-diwali-2025', 'Diwali', 'HOLIDAY', 'IN', 2025,
     '2025-10-19T18:30:00Z', '2025-10-20T18:29:59Z', 'Asia/Kolkata',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-in-gazetted-calendar-2025', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('b1000001-0000-4000-8000-000000002026', 'in-diwali-2026', 'Diwali', 'HOLIDAY', 'IN', 2026,
     '2026-11-07T18:30:00Z', '2026-11-08T18:29:59Z', 'Asia/Kolkata',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-in-gazetted-calendar-2026', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Global (UTC fixed-date)
    ('c1000001-0000-4000-8000-000000002025', 'global-new-years-day-2025', 'New Year''s Day', 'SEASONAL', 'GLOBAL', 2025,
     '2025-01-01T00:00:00Z', '2025-01-01T23:59:59Z', 'UTC',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-global-iso-calendar', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('c1000001-0000-4000-8000-000000002026', 'global-new-years-day-2026', 'New Year''s Day', 'SEASONAL', 'GLOBAL', 2026,
     '2026-01-01T00:00:00Z', '2026-01-01T23:59:59Z', 'UTC',
     '["Smartphone","Laptop","Tablet","Headphones","Earbuds","Smartwatch","Gaming Console","Monitor","Keyboard","Mouse","Storage","Networking","Camera","Accessory"]'::jsonb,
     'CURATED_STATIC', 'VERIFIED', 'curated-global-iso-calendar', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (event_key) DO NOTHING;

-- Authoritative Market-Region Attribution on Price Observations (WU-06 / ADR-07).
-- Legacy rows remain market_region = NULL (explicitly unknown and ineligible for regional seasonality).
ALTER TABLE price_observations
    ADD COLUMN market_region VARCHAR(16);

ALTER TABLE price_observations
    ADD CONSTRAINT chk_price_observations_market_region
        CHECK (market_region IS NULL OR market_region IN ('US', 'IN', 'GLOBAL'));

CREATE INDEX idx_price_observations_region_observed
    ON price_observations (market_region, observed_at ASC)
    WHERE market_region IS NOT NULL
      AND provenance_type != 'SIMULATED'
      AND verification_status = 'VERIFIED';
