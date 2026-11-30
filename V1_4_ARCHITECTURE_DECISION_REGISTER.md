# PricePilot v1.4 — Architecture Decision Register (ADR)
## Predictive Shopping Intelligence & UI/UX Revamp

**Target Release:** v1.4  
**Target Branch:** `develop`  
**Date:** 2026-12-01 (Stakeholder Decisions Confirmed Edition)  
**Status Taxonomy:**
- `APPROVED`: Formally confirmed and authorized by explicit stakeholder decision or baseline invariant.
- `RECOMMENDED — AWAITING APPROVAL`: Proposal submitted for explicit stakeholder sign-off prior to execution.
- `OPEN`: Architectural decision gate requiring stakeholder selection prior to production commitment.
- `DEFERRED`: Formally postponed to a post-v1.4 release.
- `REQUIRES EVIDENCE`: Empirical decision gated by live data collection, network verification, or benchmark backtesting.

---

## 1. ADR Governance & Migration Reconciliation Table

This register tracks all 17 architectural decisions for PricePilot v1.4. All 17 ADRs have been formally reviewed, with explicit stakeholder decisions recorded on 2026-12-01.

| ADR ID | Decision Title | Status | Category | Stakeholder Decision Recorded |
| :--- | :--- | :--- | :--- | :--- |
| **ADR-01** | Canonical Price Observation Storage Model (`price_observations`) | `APPROVED` | Schema & Ingestion | Approved (2026-12-01) |
| **ADR-02** | Dual-Currency Representation & Conversion Auditability | `APPROVED` | Core Monetary | Approved (2026-12-01) |
| **ADR-03** | Orthogonal Provenance, Verification, and Freshness Taxonomy | `APPROVED` | Data Integrity | Pre-approved Baseline |
| **ADR-04** | Genuine Observations ($N$) vs. Resampled Time-Series Grids | `APPROVED` | Time-Series Data | Pre-approved Baseline |
| **ADR-05** | Prediction Interval Uncertainty & Independent Calibration Protocol | `APPROVED` | Statistical Engine | Approved (2026-12-01) |
| **ADR-06** | Walk-Forward Benchmark Evaluation & Model Fallback | `APPROVED` | Model Evaluation | Pre-approved Baseline |
| **ADR-07** | Factual Event Calendar vs. Empirical Effect Estimation | `APPROVED` | Seasonality Intelligence | Pre-approved Baseline |
| **ADR-08** | Distribution-Grounded Simulation & Potential Upward Price Exposure | `APPROVED` | Decision Simulation | Approved (2026-12-01) |
| **ADR-09** | Purchase Timing Decision Taxonomy & Consumer Compatibility | `APPROVED` | Decision Engine | Pre-approved Baseline |
| **ADR-10** | Predictive Alert State Machine & Enforceable Outbox Recovery | `APPROVED` | Notifications | Approved (2026-12-01) |
| **ADR-11** | Normalized Structured Shopping Plans & Canonical Lifecycles | `APPROVED` | Planning Domain | Approved (2026-12-01) |
| **ADR-12** | Post-V1.20 Database Migration Inventory & Guarded Image Rollback | `APPROVED` | Database Operations | Approved (2026-12-01) |
| **ADR-13** | UI Revamp Parallelization, Fixtures & 3D Centerpiece Fallback | `APPROVED` | Frontend Architecture | Pre-approved Baseline |
| **ADR-14** | Automated Price Collection Source (Mock vs Commercial API) | `APPROVED (Option A)` | Data Ingestion | Option A Confirmed (2026-12-01) |
| **ADR-15** | Statistical Forecasting Host Service Location (Java 21 vs Python) | `APPROVED (Option A)` | Forecasting Host | Option A Confirmed (2026-12-01) |
| **ADR-16** | Conversational AI Chatbot Scope Deferral | `APPROVED` | Scope Boundary | Pre-approved Baseline |
| **ADR-17** | Simulated Data Backend Isolation Policy | `APPROVED` | Core Data Security | Pre-approved Baseline |

---

## 2. Decision Register Details

### ADR-01: Canonical Price Observation Storage Model (`price_observations`)
- **Status:** `APPROVED`
- **Context:** The legacy `price_histories` table records price transitions ($\text{oldPrice} \neq \text{newPrice}$). It cannot record point-in-time unchanged observations without fabricating delta events.
- **Decision:**
  - Introduce an append-only `price_observations` table via Flyway `V1.21`.
  - Retain `price_histories` unmodified for existing changelog APIs (`GET /api/v1/products/{id}/price-history`).
  - **Approval State & Implementation Authorization Boundary:**
    - *Stakeholder Approval:* Formally **`APPROVED`** by stakeholder on 2026-12-01 (authorizing 6-field partial unique indexes, decimal-native monetary handling, idempotency deduplication, and Flyway `V1.21` schema design).
    - *Implementation Authorization:* Execution of Flyway `V1.21` and table creation in code is the proposed next implementation work unit (`WU-01`), subject to a separate implementation authorization.
  - **Observation Identity & Database Uniqueness Model:**
    - *Observation Identity Definition:* Observation identity is defined by the **Complete Serialized Observation**:
      $$(\text{provider\_id}, \text{product\_id}, \text{seller\_id}, \text{observed\_at}, \text{raw\_price}, \text{raw\_currency})$$
    - *Multi-Price Legitimacy & Time-Series Semantics:* In retail aggregation, distinct price quotes occurring within the same calendar second (e.g. sub-second flash-sale transitions or multi-quote publisher updates collapsed by second truncation) represent legitimate physical observations. Excluding `raw_price` and `raw_currency` from unique indexes would force legitimate price movements within the same second to collide and fail with SQL unique constraint violations.
    - *Partial Unique Indexes (Complete Observation Alignment):*
      To make the database uniqueness model and ingestion idempotency contract 100% consistent, both partial unique indexes enforce uniqueness over the complete 6-field tuple:
      ```sql
      CREATE UNIQUE INDEX uq_price_observations_seller_provider 
          ON price_observations (product_id, seller_id, provider_id, observed_at, raw_price, raw_currency) 
          WHERE seller_id IS NOT NULL;

      CREATE UNIQUE INDEX uq_price_observations_null_seller_provider 
          ON price_observations (product_id, provider_id, observed_at, raw_price, raw_currency) 
          WHERE seller_id IS NULL;
      ```
    - *Null-Seller Integrity:* Nil sentinel UUIDs (`00000000-0000-0000-0000-000000000000`) are **strictly prohibited** to preserve foreign key integrity and prevent index degradation. The partial index pattern cleanly segments nullable sellers without sentinel corruption.
    - *Exact Duplicates vs. Conflicting Observations & API Contract:*
      1. **Exact Duplicate:** Identical `(provider_id, product_id, seller_id, observed_at, raw_price, raw_currency)`. Yields an identical `idempotency_key`. Ingestion executes `ON CONFLICT (idempotency_key) DO NOTHING` at the database level. The duplicate observation is safely acknowledged as a successful request: returning `HTTP 200 OK` with JSON payload `{"status": "ACKNOWLEDGED", "idempotency_key": "...", "deduplicated": true}` (distinguished from initial insertion which returns `HTTP 201 Created` with `{"status": "CREATED", "idempotency_key": "...", "deduplicated": false}`). Duplicate ingestion is explicitly considered a successful request (2xx), fulfilling the caller's delivery guarantee. Clients treat 2xx as terminal success and cease retrying; any network-retry retransmissions arriving at PricePilot are safely deduplicated without error, dead-lettering, or duplicate storage.
      2. **Conflicting Observation / Same-Second Price Change:** Identical `(provider_id, product_id, seller_id, observed_at)` but different `raw_price` or `raw_currency`. Generates a distinct `idempotency_key` and matches no existing row in the partial unique index. Both observations are successfully persisted into `price_observations` (`HTTP 201 Created`).
    - *Integrity Implications & Downstream Resolution:*
      Storing multiple distinct price observations at the exact same second introduces potential multi-valued ambiguity for time-series consumers (e.g. daily forward-fill grids). To guarantee deterministic forecasting behavior, `PriceObservationRepository` queries enforce a strict deterministic resolution order:
      ```sql
      ORDER BY observed_at ASC, created_at DESC, id DESC
      ```
      This ensures that for any identical timestamp, the latest-ingested observation (`created_at DESC`) is deterministically selected as the authoritative closing price for that second.
  - **Timezone-Safe PostgreSQL Timestamp Normalization & Verification:**
    - *Problem with `AT TIME ZONE`:* Expression `date_trunc('second', observed_at AT TIME ZONE 'UTC')` returns a `TIMESTAMP WITHOUT TIME ZONE`. When assigned to a `TIMESTAMPTZ` column or evaluated in queries, PostgreSQL coerces it using the current session timezone (`SET timezone = '...'`), shifting the stored instant under non-UTC session timezones.
    - *Session Display Formatting vs. Stored Instant:* In PostgreSQL, `TIMESTAMPTZ` stores a single UTC epoch timestamp. The string representation displayed by `SELECT observed_at` is formatted according to the client session's active timezone (e.g., `'2026-11-22 15:00:00-05'` in New York vs `'2026-11-23 05:00:00+09'` in Tokyo). Session display strings must never be confused with the stored instant; equivalence must be evaluated using the normalized UTC instant or epoch seconds.
    - *Timezone-Safe Persistence Strategy:*
      1. Java application layer normalizes timestamps strictly in UTC prior to JDBC parameter binding using `java.time.Instant`: `rawObservedAt.truncatedTo(ChronoUnit.SECONDS)`.
      2. Python application layer normalizes timestamps strictly in UTC: `raw_observed_at.astimezone(timezone.utc).replace(microsecond=0)`.
      3. PostgreSQL DDL / SQL expressions operate strictly with explicit double-timezone roundtripping:
         ```sql
         timezone('UTC', date_trunc('second', timezone('UTC', observed_at)))
         ```
         Alternatively, `date_trunc('second', observed_at)` directly on a `TIMESTAMPTZ` column truncates sub-second fractions without shifting the UTC epoch instant, regardless of session timezone.
      4. *PostgreSQL Verification Test (Multi-Timezone Invariance):*
         Verified across supported PostgreSQL versions (PostgreSQL 14, 15, and 16):
         ```sql
         -- 1. Insert observation under US Eastern session timezone (UTC-5)
         SET timezone = 'America/New_York';
         INSERT INTO price_observations (
             id, product_id, seller_id, provider_id, source_identifier,
             raw_price, raw_currency, canonical_price, canonical_currency,
             exchange_rate, exchange_rate_source, exchange_rate_timestamp,
             observed_at, provenance_type, verification_status, idempotency_key, created_at
         ) VALUES (
             gen_random_uuid(), '7c9e6679-7425-40de-944b-e07fc1f90ae7', NULL, 'RAINFOREST_API', 'SRC-001',
             199.99, 'USD', 199.99, 'USD',
             1.0, 'IDENTITY', '2026-11-22 20:00:00Z',
             timezone('UTC', date_trunc('second', timezone('UTC', TIMESTAMPTZ '2026-11-22 20:00:00.654321Z'))),
             'LIVE', 'VERIFIED', '9f86eec3fcb1d591bc399cda896d2c6aa666df194e92b74916d7346e96669f52', NOW()
         );

         -- 2. Read observation under Japan Standard Time session timezone (UTC+9)
         SET timezone = 'Asia/Tokyo';
         
         -- Verify normalized UTC instant matches canonical ISO-8601 string and epoch
         SELECT to_char(observed_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS utc_iso,
                EXTRACT(EPOCH FROM observed_at) AS epoch_seconds
         FROM price_observations 
         WHERE idempotency_key = '9f86eec3fcb1d591bc399cda896d2c6aa666df194e92b74916d7346e96669f52';
         -- Output GUARANTEED:
         -- utc_iso: '2026-11-22T20:00:00Z' (matches canonical serialized timestamp byte-for-byte)
         -- epoch_seconds: 1795377600 (exact UTC instant preserved across all session timezones)
         ```
  - **Deterministic Decimal-Native Validation & Serialization Contract:**
    - Floating-point representations (`float`, `double`) are **strictly prohibited** across ingestion, serialization, and hashing to eliminate IEEE-754 binary floating-point rounding artifacts.
    - *Ingestion & JSON Parsing Mechanism:*
      - **Java:** Jackson `ObjectMapper` configured with `DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS`. Numeric JSON tokens are parsed directly into `java.math.BigDecimal`. Non-numeric tokens (`NaN`, `Infinity`) trigger immediate deserialization failure (`JsonParseException`).
      - **Python:** Pydantic v2 model using `Decimal` field types with core JSON parser (`model_validate_json`), or standard library `json.loads(..., parse_float=Decimal)`. Binary float conversion is completely bypassed.
    - *Domain Validation Rules (Identical in Java and Python):*
      1. **Finite Check:** Non-finite values (`NaN`, `Infinity`, `-Infinity`, `sNaN`) are strictly rejected with validation error (`400 Bad Request`).
      2. **Non-Negative Price Check:** Negative prices are strictly rejected (`price < 0`) per domain invariants.
      3. **Negative-Zero Normalization:** Negative zero (`-0.00`, `-0`) is normalized to positive `0.00`.
      4. **Precision & Scale Validation:** Non-zero precision beyond two decimal places is strictly rejected (`scale > 2` or `exponent < -2` after stripping trailing zeros). No rounding of non-zero fractional cents is permitted (e.g. `10.005` is strictly rejected, not rounded to `10.01`).
      5. **Excess Trailing Zero Policy:** Excess trailing zero precision (e.g. `199.990`, `10.000`) is permitted and normalized to exactly two decimal places, behaving identically in Java and Python.
      6. **Canonical Serialization:** Formatted with standard period delimiter and exactly two fractional decimal places without scientific notation.
    - *Implementation Specification:*
      - **Java (`BigDecimal` — Pre-Allocation Guarded Serialization):**
        ```java
        public static String validateAndSerializePrice(BigDecimal rawPrice) {
            if (rawPrice == null) throw new IllegalArgumentException("Price cannot be null");
            if (rawPrice.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Price must be non-negative: " + rawPrice);
            }
            // 1. Handle zero and negative-zero-equivalent values directly
            if (rawPrice.compareTo(BigDecimal.ZERO) == 0) {
                return "0.00";
            }
            // 2. Strip trailing zeros
            BigDecimal stripped = rawPrice.stripTrailingZeros();
            // 3. Reject non-zero precision beyond 2 decimal places
            if (stripped.scale() > 2) {
                throw new InvalidPriceScaleException("Price cannot have non-zero precision beyond 2 decimal places: " + rawPrice);
            }
            // 4. Enforce maximum 8 integer digits (NUMERIC(10,2) limit) BEFORE plain-string construction
            // Widen precision to long before subtraction to eliminate 32-bit signed integer overflow when scale is extremely negative.
            // E.g., for 1E+2147483647 (precision=1, scale=-2147483647), 32-bit (1 - (-2147483647)) overflows to -2147483648 <= 8.
            // Widening to long yields 1L - (-2147483647L) = 2147483648L > 8L, correctly rejecting before plain-string allocation.
            if ((long) stripped.precision() - stripped.scale() > 8L) {
                throw new IllegalArgumentException("Price magnitude exceeds NUMERIC(10,2) limit (max 8 integer digits): " + rawPrice);
            }
            // 5. Canonical two-decimal formatting
            return stripped.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        }
        ```
      - **Python (`Decimal` — Pre-Allocation Hardened Tuple Validation):**
        ```python
        from decimal import Decimal, Context, ROUND_HALF_UP

        class InvalidPriceScaleException(ValueError):
            pass

        def validate_and_serialize_price(val: Decimal) -> str:
            # 1. Require actual Decimal instance (reject floats and implicit conversions)
            if not isinstance(val, Decimal):
                raise TypeError(f"Price must be a decimal.Decimal instance, got {type(val).__name__}")

            # 2. Reject non-finite values (NaN, sNaN, Infinity, -Infinity)
            if not val.is_finite():
                raise ValueError("Price must be a finite decimal number (NaN/Infinity rejected)")

            # 3. Inspect exact Decimal tuple (bypasses decimal context prec/rounding entirely)
            sign, digits, exp = val.as_tuple()

            # Zero check & negative zero normalization (0, -0, 0.00, -0.00 -> "0.00")
            if not digits or all(d == 0 for d in digits):
                return "0.00"

            # Reject negative prices
            if sign == 1:
                raise ValueError(f"Price must be non-negative: {val}")

            # 4. Check fractional precision bounds BEFORE string allocation
            # Any non-zero digit associated with power 10^-3, 10^-4, ... (power < -2) is rejected
            if exp < -2:
                excess_count = -exp - 2
                cutoff = len(digits) - excess_count
                if cutoff < 0:
                    # All significant digits fall beyond 2 decimal places (e.g. Decimal("1e-100"))
                    raise InvalidPriceScaleException(f"Price scale exceeds 2 decimal places: {val}")
                elif any(d != 0 for d in digits[cutoff:]):
                    raise InvalidPriceScaleException(f"Price scale exceeds 2 decimal places: {val}")

            # 5. Check integer magnitude bounds BEFORE string allocation
            # Strip any leading zeros to determine significant integer power
            first_non_zero = 0
            while first_non_zero < len(digits) and digits[first_non_zero] == 0:
                first_non_zero += 1
            sig_digits = digits[first_non_zero:]
            if not sig_digits:
                return "0.00"

            # Highest power of 10 for significant digits
            highest_power = len(sig_digits) - 1 + exp
            # PostgreSQL NUMERIC(10,2) allows max 8 integer digits (max 99,999,999.99, power <= 7).
            # Extreme positive exponents (e.g. Decimal("1e100")) are rejected immediately without allocation.
            if highest_power >= 8:
                raise ValueError(f"Price magnitude exceeds NUMERIC(10,2) limit (max 8 integer digits): {val}")

            # 6. Only now construct canonical two-decimal-place representation (bounded <= 8 integer digits)
            if exp >= 0:
                int_str = "".join(str(d) for d in sig_digits) + ("0" * exp)
                frac_str = "00"
            elif exp == -1:
                d_str = "".join(str(d) for d in sig_digits)
                if len(d_str) == 1:
                    int_str, frac_str = "0", d_str + "0"
                else:
                    int_str, frac_str = d_str[:-1], d_str[-1] + "0"
            elif exp == -2:
                d_str = "".join(str(d) for d in sig_digits)
                if len(d_str) == 1:
                    int_str, frac_str = "0", "0" + d_str
                elif len(d_str) == 2:
                    int_str, frac_str = "0", d_str
                else:
                    int_str, frac_str = d_str[:-2], d_str[-2:]
            else: # exp < -2 (excess digits validated to be all zeros)
                excess_count = -exp - 2
                kept = sig_digits[:len(sig_digits) - excess_count]
                d_str = "".join(str(d) for d in kept)
                if not d_str:
                    int_str, frac_str = "0", "00"
                elif len(d_str) == 1:
                    int_str, frac_str = "0", "0" + d_str
                elif len(d_str) == 2:
                    int_str, frac_str = "0", d_str
                else:
                    int_str, frac_str = d_str[:-2], d_str[-2:]

            clean_int = int_str.lstrip("0") or "0"
            return f"{clean_int}.{frac_str}"
        ```
      - *Context-Hardening Test (Constrained Context & Extreme Exponent Immunity):*
        Demonstrates that validation cannot be compromised by an ambient Decimal context with constrained precision, and extreme inputs reject prior to large intermediate allocations:
        ```python
        # Constrain global thread context to prec=2 with rounding
        import decimal
        decimal.setcontext(Context(prec=2, rounding=ROUND_HALF_UP))

        # Tuple validation preserves exact value without rounding:
        assert validate_and_serialize_price(Decimal("199.99")) == "199.99"   # NOT rounded to 200
        assert validate_and_serialize_price(Decimal("199.990")) == "199.99"  # Trailing zero normalized
        assert validate_and_serialize_price(Decimal("10.000")) == "10.00"   # Trailing zero normalized
        assert validate_and_serialize_price(Decimal("-0.00")) == "0.00"     # Negative zero normalized
        assert validate_and_serialize_price(Decimal("99999999.99")) == "99999999.99" # Max allowed magnitude

        # Rejection of scale > 2 without rounding:
        try:
            validate_and_serialize_price(Decimal("10.005"))                  # NOT rounded to 10.01
            assert False, "Should have rejected scale > 2"
        except InvalidPriceScaleException:
            pass # Properly rejected

        # Extreme exponents rejected safely before string allocation:
        try:
            validate_and_serialize_price(Decimal("1e100"))                   # Extreme positive exponent
            assert False, "Should have rejected magnitude >= 10^8"
        except ValueError:
            pass # Properly rejected

        try:
            validate_and_serialize_price(Decimal("1e-100"))                  # Extreme negative exponent
            assert False, "Should have rejected scale > 2"
        except InvalidPriceScaleException:
            pass # Properly rejected

        # Binary float rejected:
        try:
            validate_and_serialize_price(199.99)                             # Float input rejected
            assert False, "Should have rejected float type"
        except TypeError:
            pass # Properly rejected
        ```
    - *Shared Decimal Test Vectors (Java & Python Parity):*
      | Input Literal / String | Java Result | Python Result | Canonical Output | Classification |
      | :--- | :--- | :--- | :--- | :--- |
      | `199.99` | Accepted | Accepted | `"199.99"` | Accepted |
      | `199.990` | Normalized | Normalized | `"199.99"` | Accepted (Trailing zero normalized) |
      | `10.005` | Rejected | Rejected | N/A | Rejected (`InvalidPriceScaleException`, scale $> 2$) |
      | `10.000` | Normalized | Normalized | `"10.00"` | Accepted (Trailing zeros normalized) |
      | `0.00` | Accepted | Accepted | `"0.00"` | Accepted |
      | `-0.00` | Normalized | Normalized | `"0.00"` | Accepted (Negative zero normalized) |
      | `99999999.99` | Accepted | Accepted | `"99999999.99"` | Accepted (Maximum NUMERIC(10,2) value) |
      | `100000000.00` | Rejected | Rejected | N/A | Rejected (Exceeds 8 integer digits) |
      | `1e100` | Rejected | Rejected | N/A | Rejected (Extreme positive exponent, $> 8$ digits) |
      | `1E+2147483647` | Rejected | Rejected | N/A | Rejected (Extreme positive exponent, `(long)precision - scale = 2147483648L > 8L`, prevents 32-bit int overflow) |
      | `1e-100` | Rejected | Rejected | N/A | Rejected (Extreme negative exponent, scale $> 2$) |
      | `199.99` (float) | Rejected | Rejected | N/A | Rejected (`TypeError`, binary float prohibited) |
      | `NaN` | Rejected | Rejected | N/A | Rejected (Non-finite value) |
      | `Infinity` | Rejected | Rejected | N/A | Rejected (Non-finite value) |
  - **Canonical Idempotency Hash Serialization:**
    - The column `idempotency_key VARCHAR(64) UNIQUE NOT NULL` stores a deterministic SHA-256 hexadecimal hash computed over a strictly canonicalized UTF-8 payload.
    - **Contract Versioning:** Unversioned v1 fixed payload. Any structural modification, field additions, or delimiter alterations will require an explicit version prefix (e.g. `v2|...`) or a distinct storage column.
    - **Serialization Format:** Exactly six fixed fields concatenated in strict order using the pipe (`|`) character as the exclusive field separator. No field labels, keys, or JSON wrappers:
      `provider_id|product_id|seller_id|observed_at_utc|raw_price|raw_currency`
    - **Exact Field Normalization Rules:**
      1. **Delimiter Prohibition:** The pipe character (`|`) is **strictly forbidden** in every input field. Ingestion validation strictly rejects any payload where any component field contains a pipe character prior to hashing.
      2. **Empty-String & Whitespace Handling:** All fields are trimmed of leading and trailing whitespace prior to validation. Empty strings are strictly forbidden for required fields (`provider_id`, `product_id`, `observed_at_utc`, `raw_price`, `raw_currency`). For nullable `seller_id`, an absent, null, or empty input normalizes to the literal sentinel `NONE`.
      3. `provider_id`: Trimmed uppercase alphanumeric and underscore string matching `^[A-Z0-9_]{1,64}$` (e.g. `RAINFOREST_API`, `MOCK_FEED`).
      4. `product_id`: Trimmed canonical lowercase 36-character hyphenated UUID string matching `^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$`.
      5. `seller_id`: If present, trimmed canonical lowercase 36-character hyphenated UUID string; if NULL or empty, the literal string `NONE` (reserved sentinel, cannot represent a valid seller UUID).
      6. `observed_at_utc`: ISO-8601 UTC timestamp truncated to second precision with uppercase `Z`: `YYYY-MM-DDTHH:MM:SSZ` (e.g. `2026-11-22T20:00:00Z`).
      7. `raw_price`: Canonical decimal string formatted with standard period and exactly two decimal places using the decimal-native representation specified above.
      8. `raw_currency`: Trimmed uppercase 3-letter ISO-4217 currency code matching `^[A-Z]{3}$` (e.g. `USD`, `EUR`).
    - **Deterministic Byte Representation & Worked Verification Examples:**
      - *Worked Example 1 (Exact Duplicate Baseline):*
        - Input: `provider_id = "  RAINFOREST_API  "`, `product_id = "7C9E6679-7425-40DE-944B-E07FC1F90AE7"`, `seller_id = null`, `observed_at = "2026-11-22T20:00:00.123456Z"`, `raw_price = 199.99`, `raw_currency = "usd"`
        - Normalized: `RAINFOREST_API|7c9e6679-7425-40de-944b-e07fc1f90ae7|NONE|2026-11-22T20:00:00Z|199.99|USD` (88 bytes)
        - Hex bytes: `5241494e464f524553545f4150497c37633965363637392d373432352d343064652d393434622d6530376663316639306165377c4e4f4e457c323032362d31312d32325432303a30303a30305a7c3139392e39397c555344`
        - Computed SHA-256: `9f86eec3fcb1d591bc399cda896d2c6aa666df194e92b74916d7346e96669f52`
        - Ingestion action: Inserts row (`HTTP 201 Created`). Subsequent arrival of identical payload generates identical hash; `ON CONFLICT (idempotency_key) DO NOTHING` safely deduplicates, returning `HTTP 200 OK` with `{"status": "ACKNOWLEDGED", "deduplicated": true}`.
      - *Worked Example 2 (Same-Second Price Change / Conflicting Observation):*
        - Input: Same source/product/seller/timestamp, but price updated to `189.99`:
          `provider_id = "RAINFOREST_API"`, `product_id = "7c9e6679-7425-40de-944b-e07fc1f90ae7"`, `seller_id = null`, `observed_at = "2026-11-22T20:00:00.850Z"`, `raw_price = 189.99`, `raw_currency = "USD"`
        - Normalized: `RAINFOREST_API|7c9e6679-7425-40de-944b-e07fc1f90ae7|NONE|2026-11-22T20:00:00Z|189.99|USD` (88 bytes)
        - Hex bytes: `5241494e464f524553545f4150497c37633965363637392d373432352d343064652d393434622d6530376663316639306165377c4e4f4e457c323032362d31312d32325432303a30303a30305a7c3138392e39397c555344`
        - Computed SHA-256: `ace39c018c5cde9f749a4e6694f5c8d61f3e826c8d2928ef95d2238bc9d3b150`
        - Ingestion action: Because partial unique index covers `(..., raw_price, raw_currency)`, both `199.99` and `189.99` are safely persisted (`HTTP 201 Created`) without unique constraint collision. In downstream forecasting, `ORDER BY observed_at ASC, created_at DESC` resolves `189.99` as the active price.
      - *Worked Example 3 (Trailing Zero & Negative Zero Parity Vector):*
        - Input: `provider_id = "BEST_BUY"`, `product_id = "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d"`, `seller_id = "b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e"`, `observed_at = "2026-11-22T20:00:00.999Z"`, `raw_price = -0.00`, `raw_currency = "USD"`
        - Normalized: `BEST_BUY|a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d|b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e|2026-11-22T20:00:00Z|0.00|USD` (112 bytes)
        - Hex bytes: `424553545f4255597c61316232633364342d653566362d376138622d396330642d3165326633613462356336647c62326333643465352d663661372d386239632d306431652d3266336134623563366437657c323032362d31312d32325432303a30303a30305a7c302e30307c555344`
        - Computed SHA-256: `481dcfaf9ebc3732fcec555178560e1c072b2abc5e5eebb8554bea7f02f1ce3f`
        - Ingestion action: Demonstrates identical cross-language parity for sub-second truncation, negative-zero normalization, and non-null seller UUID formatting.
- **Consequences:** Eliminates sentinel UUID corruption; resolves database uniqueness contradiction; ensures timezone and decimal determinism; separates point observations from price change logs.

---

### ADR-02: Dual-Currency Representation & Conversion Auditability
- **Status:** `APPROVED`
- **Context:** Observations collected from global merchants require preserving the original observed price and currency while supporting canonical USD calculations. Currency conversion failures must never persist unverified estimates.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01. Table `price_observations` stores both raw observed values and canonical values:
    - `raw_price` (`NUMERIC(10,2)` NOT NULL, `CHECK (raw_price >= 0)`), `raw_currency` (`VARCHAR(3)` NOT NULL)
    - `canonical_price` (`NUMERIC(10,2)` NOT NULL, `CHECK (canonical_price >= 0)`), `canonical_currency` (`VARCHAR(3)` NOT NULL DEFAULT `'USD'`)
    - `exchange_rate` (`NUMERIC(12,6)` NOT NULL, `CHECK (exchange_rate > 0)`)
    - `exchange_rate_source` (`VARCHAR(50)` NOT NULL), `exchange_rate_timestamp` (`TIMESTAMP WITH TIME ZONE` NOT NULL)
  - All timestamps use `TIMESTAMP WITH TIME ZONE` stored in UTC.
  - *Conversion Failure Rule:* If `CurrencyRateService` cannot supply a verified rate at `observed_at`, the record is rejected at the validation boundary. Persisting an unverified conversion is forbidden.
  - *Same-Currency Rule:* When `raw_currency = canonical_currency`, `exchange_rate = 1.0`, `exchange_rate_source = 'IDENTITY'`, and `exchange_rate_timestamp = observed_at`.
- **Consequences:** Complete auditability; deterministic historical backtesting; zero phantom converted data.

---

### ADR-03: Orthogonal Provenance, Verification, and Freshness Taxonomy
- **Status:** `APPROVED` (Finalized 2026-12-01)
- **Context:** Codebase previously conflated source channel, data authenticity, verification, and age into overloaded fields.
- **Decision:** Establish three strictly orthogonal dimensions:
  1. **Provenance (Authenticity):** `LIVE` (real merchant feed/scrape), `OFFLINE_SNAPSHOT` (captured historical snapshot), `SIMULATED` (offline mock fixture).
     - *Provider Channel:* `CATALOG` is classified as a provider identifier (`provider_id`), not a provenance type.
  2. **Verification Status (Confidence):** `VERIFIED` (cryptographically validated, partner-confirmed, or staff-inspected), `UNVERIFIED` (raw unconfirmed scrape/feed).
  3. **Freshness (Temporal Validity):** Derived dynamically from observation age: `FRESH` ($\le 168\text{ hours}$ / 7 days), `STALE` ($> 168\text{ hours}$). Not persisted as a static column to prevent data corruption at rest.
  4. **Deferred Dimensions (Credibility & Source Classification):** Separate credibility and source-classification dimensions are formally DEFERRED. No speculative fields, enums, scores, or algorithms are permitted.
  5. **Future Timestamp Rejection Invariant:** Future `observed_at` timestamps (`observed_at > CURRENT_TIMESTAMP`) are strictly prohibited and enforced at the PostgreSQL database boundary via a `BEFORE INSERT OR UPDATE` trigger.
- **Consequences:** Clean separation of concerns; enables strict query-level isolation of simulated records; guarantees temporal physical validity at database storage boundary.

---

### ADR-04: Genuine Observations ($N$) vs. Resampled Time-Series Grids
- **Status:** `APPROVED`
- **Context:** Time-series algorithms require regular temporal intervals ($\Delta t = 1\text{ day}$), but carry-forward values must never masquerade as real data points. Multiple sellers or providers reporting on the same day must not artificially inflate sample sizes. Session timezones must not cause non-deterministic date boundary shifts.
- **Decision:**
  - **Canonical Definition of Observation Sample Size ($N$):** $N$ is strictly defined as the count of **distinct UTC calendar days** on which at least one eligible, verified genuine observation exists for product $P$:
    $$N = \left|\left\{ \text{DATE}(\text{observed\_at} \text{ AT TIME ZONE 'UTC'}) \mid (P, s, \text{prov}, \text{observed\_at}) \in \mathcal{O}_{\text{eligible}} \right\}\right|$$
    where an observation is eligible if and only if $\text{provenance\_type} \neq \text{'SIMULATED'} \land \text{verification\_status} = \text{'VERIFIED'}$.
  - **UTC Calendar Semantics Across Services:**
    - SQL extraction: `DATE(observed_at AT TIME ZONE 'UTC')` or `(observed_at AT TIME ZONE 'UTC')::date`.
    - Java parsing: `observedAt.withZoneSameInstant(ZoneOffset.UTC).toLocalDate()`.
    - Python parsing: `observed_at.astimezone(datetime.timezone.utc).date()`.
    - Midnight Edge Cases: Observations at `23:59:59Z` and `00:00:01Z` fall into distinct consecutive UTC calendar days, each contributing 1 to $N$. Multiple quotes on the same UTC date contribute **exactly 1** to $N$.
  - **In-Memory Daily Resampling:** Daily zero-order hold (forward-fill) resampling occurs strictly in-memory during preprocessing on a UTC calendar grid. Forward-filled grid points contribute **$0$** to $N$.
  - **Evidence Thresholds for $N$ & Frontend Visibility:**
    - **$N < 3$:** Strict mathematical abstention (`INSUFFICIENT_DATA`). Point forecasts, intervals, simulation probabilities, and signals are suppressed.
    - **$3 \le N < 5$:** Minimal point forecast only (naive drift / mean). Uncertainty intervals and probabilities are suppressed (`intervals = null`, `probabilities = null`). In the frontend UI, **continuous forecast trajectory lines and fan curves are SUPPRESSED**; the UI renders only a labeled point-only badge: *"Projected 30d Baseline: $X (Point Estimate Only — Insufficient history for trend curve)"*.
    - **$N \ge 5$:** Eligible for walk-forward evaluation; full forecast trajectory curves are displayed.
  - **Discontinuity Rule:** If an observation gap exceeds 14 consecutive UTC calendar days, the series is flagged `DISCONTINUOUS`. The engine truncates to the latest continuous segment or abstains if $N_{\text{recent}} < 3$.
  - **Source Staleness:** If the newest observation is $> 7$ UTC days old, forecasts are flagged `STALE_BASELINE` and suppressed from active purchase timing recommendations.
- **Consequences:** Eliminates synthetic sample inflation; guarantees deterministic UTC date boundary behavior; aligns API contracts with UI visualization rules.

---

### ADR-05: Prediction Interval Uncertainty & Independent Calibration Protocol
- **Status:** `APPROVED`
- **Context:** Prediction intervals represent future individual price realization bounds, not confidence intervals on mean lines. Residuals across different forecast horizons must not be mixed. Data leakage must be prevented by separating tuning, residual construction, and holdout evaluation. Furthermore, empirical interval coverage must be decoupled from drop-probability calibration, as validating tail quantiles does not validate full probability calibration.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01 (authorizing 3-partition split, non-overlapping residual pools, exhaustive calibration tiers, and independent 5-criteria Brier/ECE release gate).
  - **Independent 3-Partition Evaluation Sequence:**
    1. **Training & Model Selection Set ($\mathcal{D}_{\text{train}}$):** Earliest chronological observations. Requires at least $N_{\text{fit}} \ge 30$ distinct genuine UTC observation days. Used for parameter estimation (e.g. Holt $\alpha, \beta$) and benchmark comparison against Naive Drift.
    2. **Residual Calibration Set ($\mathcal{D}_{\text{calib}}$):** Next chronological block. Model parameters are **frozen**. Non-overlapping forecast origins (spaced $\ge h$ days apart) generate the out-of-sample residual pool $\{e_{t+h}\}$ used to construct empirical prediction intervals and ECDF-based drop probabilities.
    3. **Independent Evaluation Set ($\mathcal{D}_{\text{eval}}$):** Final chronological holdout block. Parameters and residual bounds are **completely frozen**. Independent empirical validation is executed separately for prediction intervals and drop probabilities.
    - **Zero Data Leakage:** Observations in $\mathcal{D}_{\text{eval}}$ are **never used to tune model parameters or construct the residual quantile bounds**.
  - **Reconciliation of Calibration & Sample Thresholds (Engineering Choices):**
    To eliminate ambiguity between thresholds ($N \ge 3$, $N \ge 5$, $N_{\text{fit}} \ge 30$, $M \ge 10$, $M \ge 30$), thresholds are explicitly separated by functional purpose:
    1. *Point Forecast Execution Threshold:* Requires $N \ge 3$ distinct genuine UTC observation days. If $N < 3$, mandatory abstention occurs (`ForecastStatus.INSUFFICIENT_DATA`). For $3 \le N < 5$, point forecasts are strictly provisional (point estimate badge only; continuous trend curves and uncertainty bands are suppressed in the UI). Full continuous curve rendering requires $N \ge 5$.
    2. *Training Partition Fitting Threshold:* Requires $N_{\text{fit}} \ge 30$ distinct genuine UTC days within $\mathcal{D}_{\text{train}}$ to fit Holt trend parameters and backtest against the Naive Drift baseline.
    3. *Residual Sample & Calibration Tiers for Horizon $h$ ($M_{\text{calib}, h}$ and $M_{\text{eval}, h}$ non-overlapping origins):*
       - **Tier 1 — Empirical Calibration (Full Confidence):** Both sample counts are at least 30 ($M_{\text{calib}, h} \ge 30$ AND $M_{\text{eval}, h} \ge 30$). Non-parametric empirical quantile prediction intervals: $[\hat{Y}_{T+h} + Q_{e,h}(\alpha/2), \hat{Y}_{T+h} + Q_{e,h}(1-\alpha/2)]$. Lower-price drop probabilities ($P_{\text{drop}}$) are derived via empirical ECDF on $\mathcal{D}_{\text{calib}}$ and released iff passing the independent 5-criteria release gate on frozen $\mathcal{D}_{\text{eval}}$.
       - **Tier 2 — Provisional Moderate-Sample Parametric Bounds:** Both sample counts are at least 10, and at least one is below 30 ($M_{\text{calib}, h} \ge 10$ AND $M_{\text{eval}, h} \ge 10$ AND ($M_{\text{calib}, h} < 30$ OR $M_{\text{eval}, h} < 30$)). Permitted strictly if Shapiro-Wilk test on residuals does not reject normality ($p > 0.05$) AND Ljung-Box test confirms negligible serial correlation ($p > 0.05$), using Student's $t$ ($\nu = M_{\text{calib}, h} - 1$) for provisional prediction intervals only; marked `calibrationStatus: PROVISIONAL_PARAMETRIC`. Drop probabilities are **strictly suppressed** (`dropProbability = null`) in every Tier 2 case. If normality is rejected ($p \le 0.05$) or serial dependence exists, Chebyshev dispersion bounds are labeled strictly as `ROUGH_DISPERSION_BOUNDS` or suppressed, and drop probabilities remain strictly suppressed (`null`). Parametric approximations are strictly prohibited from bypassing the holdout Brier/ECE release gate.
       - **Tier 3 — Mandatory Abstention:** Either sample count is below 10 ($M_{\text{calib}, h} < 10$ OR $M_{\text{eval}, h} < 10$). Mandatory abstention: prediction intervals are strictly suppressed in the API (`intervals = null`) and displayed only as descriptive non-probabilistic historical min-max ranges in the UI. Drop probabilities are strictly suppressed (`dropProbability = null`). Status is marked `INSUFFICIENT_CALIBRATION_DATA`.
       - *Exhaustive Calibration-Tier Decision Matrix:*
         | $M_{\text{calib}, h}$ | $M_{\text{eval}, h}$ | Calibration Tier | Prediction Intervals Behavior | Drop Probability ($P_{\text{drop}}$) | Governance & Release Rationale |
         | :---: | :---: | :--- | :--- | :--- | :--- |
         | **30** | **30** | **Tier 1** | Empirical quantile intervals $[\hat{Y} + Q(\alpha/2), \hat{Y} + Q(1-\alpha/2)]$ | Derived via ECDF; released iff 5-criteria gate passes | Both $\ge 30$: Full empirical calibration |
         | **35** | **15** | **Tier 2** | Provisional Student's $t$ ($\nu=34$) if normal & independent | **Strictly Suppressed** (`null`) | $M_{\text{eval}} = 15 < 30$ fails holdout gate Criterion 1 |
         | **15** | **35** | **Tier 2** | Provisional Student's $t$ ($\nu=14$) if normal & independent | **Strictly Suppressed** (`null`) | $M_{\text{calib}} = 15 < 30$ lacks empirical ECDF sample |
         | **29** | **30** | **Tier 2** | Provisional Student's $t$ ($\nu=28$) if normal & independent | **Strictly Suppressed** (`null`) | $M_{\text{calib}} = 29 < 30$ falls below Tier 1 boundary |
         | **10** | **29** | **Tier 2** | Provisional Student's $t$ ($\nu=9$) if normal & independent | **Strictly Suppressed** (`null`) | Both $\ge 10$, but $M_{\text{eval}} < 30$ and $M_{\text{calib}} < 30$ |
         | **35** | **9** | **Tier 3** | **Suppressed in API** (`null`); descriptive min-max in UI | **Strictly Suppressed** (`null`) | $M_{\text{eval}} = 9 < 10$ triggers mandatory abstention |
         | **9** | **35** | **Tier 3** | **Suppressed in API** (`null`); descriptive min-max in UI | **Strictly Suppressed** (`null`) | $M_{\text{calib}} = 9 < 10$ triggers mandatory abstention |
    - *Distinction Between 10 and 30:* The threshold $M \ge 30$ represents the operational sample size required to claim **empirical distribution-free calibration** without distributional assumptions. The threshold $10 \le M < 30$ represents a **provisional fallback tier** requiring strict diagnostic normality checks. Neither threshold is a mathematical guarantee; both are operational engineering heuristics.
  - **Partition Feasibility per Forecast Horizon:**
    - The chronological 60/20/20 split does not guarantee that every time series satisfies non-overlapping origin requirements across all horizons.
    - Forecast origins $t_i$ in $\mathcal{D}_{\text{calib}}$ and $\mathcal{D}_{\text{eval}}$ must satisfy $t_{i+1} \ge t_i + h$. A partition of length $T_{\text{partition}}$ calendar days yields at most $\lfloor T_{\text{partition}} / h \rfloor$ non-overlapping origins:
      - Horizon $h=7$ requires $T \ge 210$ partition days for $M=30$, and $T \ge 70$ days for $M=10$.
      - Horizon $h=14$ requires $T \ge 420$ partition days for $M=30$, and $T \ge 140$ days for $M=10$.
      - Horizon $h=30$ requires $T \ge 900$ partition days for $M=30$, and $T \ge 300$ days for $M=10$.
    - **Horizon-Specific Feasibility & Abstention:** Calibration status and capability are strictly **horizon-specific** (`status_7d`, `status_14d`, `status_30d`). A series with 250 calendar days in $\mathcal{D}_{\text{calib}}$ may achieve Tier 1 calibration for $h=7$ ($M=35$), Tier 2 provisional bounds for $h=14$ ($M=17$), and mandatory abstention for $h=30$ ($M=8 < 10$, `INSUFFICIENT_CALIBRATION_DATA`).
    - Residuals are **never pooled across horizons**, and observations from $\mathcal{D}_{\text{eval}}$ are **never reused** for model fitting or quantile construction.
  - **Operationalized Distribution-Shift Monitoring & Statistical Limitations:**
    - *Candidate Engineering Heuristics:* Rolling two-sample Kolmogorov-Smirnov (KS) tests and variance-ratio comparisons are explicitly designated as **operational monitoring heuristics**, not formal asymptotic proofs of stationarity or distribution shift.
    - *Statistical Limitations in Retail Time-Series:*
      1. *Ties & Discreteness:* The continuous KS test assumes continuous i.i.d. variables without ties. Retail prices cluster around psychological ending points (e.g. $.99), and unchanged prices produce exact zero-residual ties, violating continuity assumptions and making standard asymptotic $p$-values conservative or biased.
      2. *Residual Autocorrelation:* While origin spacing ($t_{i+1} \ge t_i + h$) removes moving-average $\text{MA}(h-1)$ dependence, macro retail regimes or supply shocks can induce persistent autocorrelation, violating i.i.d. assumptions.
      3. *Variance Ratio vs. Formal F-Test:* The variance ratio threshold $F = s^2_{\text{recent}} / s^2_{\text{calib}} > 2.0$ (or $< 0.5$) is an **empirical heuristic tripwire**, not a formal Fisher's $F$-test. Retail price residuals exhibit leptokurtic heavy tails; formal $F$-distribution critical values would induce severe false-positive inflation.
    - *Monitoring Protocol & Repeated-Testing Guard:*
      - Rolling evaluation window: recent $W = 30$ non-overlapping evaluation residuals for horizon $h$ (minimum sample count $W_{\min} = 15$).
      - *Repeated-Test False-Positive Guard:* Because periodic testing on rolling windows accumulates $\alpha$-risk, a single borderline failure ($p < 0.05$ or $F > 2.0$) generates a **provisional anomaly warning** without immediately triggering state transition. Shift is formally declared only upon:
        - **Two consecutive non-overlapping test windows** failing ($p < 0.05$ on KS test or $F > 2.0$ / $F < 0.5$ on variance ratio), OR
        - A **single extreme outlier failure** ($p < 0.01$ on KS test or $F > 3.0$ / $F < 0.33$).
    - *Status Transition & Scope:* Upon confirmation, status transitions to `calibrationStatus: UNCALIBRATED_DISTRIBUTION_SHIFT`.
      - *Horizon-Specific Isolation:* Applied strictly to the affected horizon $h$. Uncertainty intervals and drop probabilities for that horizon are suppressed from active purchase recommendations.
      - *Global Series Shift:* If rolling raw price variance across the entire series shifts by $> 2.0\times$ relative to baseline, all horizons transition to `UNCALIBRATED_DISTRIBUTION_SHIFT`.
    - *Recalibration Evidence Prerequisites:* Recalibration cannot occur immediately after shift. It requires observing at least $M_{\text{new}, h} \ge 30$ fresh non-overlapping origins under the new regime with variance stabilizing for at least 30 calendar days before re-estimating parameters on $\mathcal{D}_{\text{train}}$ and reconstructing residual pools on $\mathcal{D}_{\text{calib}}$.
  - **Separation of Interval Coverage from Drop-Probability Validation:**
    - **Claim A: Prediction Interval Coverage Validation:**
      - Evaluated on $\mathcal{D}_{\text{eval}}$: $\hat{C}_h = \frac{1}{M_{\text{eval}, h}} \sum_{i=1}^{M_{\text{eval}, h}} \mathbf{1}\left\{ Y_{t_i+h} \in [\hat{L}_{t_i+h}, \hat{U}_{t_i+h}] \right\}$.
      - Nominal 80% target coverage band: $[75\%, 85\%]$.
      - Nominal 95% target coverage band: $[90\%, 98\%]$.
      - If empirical coverage on $\mathcal{D}_{\text{eval}}$ falls outside target bands, status is marked `intervalCoverageStatus: UNCALIBRATED`.
    - **Claim B: Drop-Probability Validation & Deterministic Release Criteria:**
      - Drop probabilities $\hat{p}_i = \hat{P}(Y_{t_i+h} < P_{t_i})$ estimated via non-parametric ECDF on $\mathcal{D}_{\text{calib}}$ residuals are independently scored against realized binary lower-price outcomes $y_i = \mathbf{1}\{Y_{t_i+h} < P_{t_i}\}$ on $\mathcal{D}_{\text{eval}}$.
      - **Deterministic Policy for Reliability Bins & Climatology Edge Cases:**
        1. *Five Equal-Width Bins:* Probabilities partitioned into $B_1 = [0.0, 0.2), B_2 = [0.2, 0.4), B_3 = [0.4, 0.6), B_4 = [0.6, 0.8), B_5 = [0.8, 1.0]$.
        2. *Sparse & Empty Bin Sample-Weighted ECE Contribution:*
           - **Empty Bins:** An empty bin ($|B_b| = 0$) contributes zero to sample-weighted ECE because its sample weight is zero: $\frac{0}{M_{\text{eval}, h}} |\bar{p}_b - \bar{y}_b| = 0$.
           - **Non-Empty Sparse Bins:** Every non-empty bin ($|B_b| > 0$) contributes to the sample-weighted ECE, including bins containing fewer than five observations ($0 < |B_b| < 5$). Sparse non-empty bins are **not** excluded or truncated from the ECE calculation.
        3. *Separate Eligibility Gate for Minimum Bin Population:*
           - The requirement that bins contain $\ge 5$ observations is a **separate calibration-claim eligibility gate**, not an ECE calculation exclusion.
           - To ensure empirical support across the probability distribution, **at least 3 of the 5 bins must contain 5 or more observations** ($\sum_{b=1}^5 \mathbf{1}\{|B_b| \ge 5\} \ge 3$).
           - If fewer than 3 bins contain $\ge 5$ observations, empirical calibration cannot be claimed; status is marked `probabilityCalibrationStatus: UNCALIBRATED_SPARSE_BINS`, and `dropProbability` remains `null`.
        4. *Zero-Variance Climatology Denominator:* Climatology Brier score is $BS_{\text{climatology}} = \bar{y}(1 - \bar{y})$. If all realized outcomes in $\mathcal{D}_{\text{eval}}$ are identical (either all prices dropped, $\bar{y} = 1$, or no prices dropped, $\bar{y} = 0$), $BS_{\text{climatology}} = 0$. In this case, BSS is mathematically undefined (division by zero), and the sample lacks empirical diversity to prove skill over base rate $\to$ status is `probabilityCalibrationStatus: UNCALIBRATED_ZERO_VARIANCE`, and `dropProbability` is suppressed (`null`).
      - **Authoritative 5-Criteria Release Gate for Calibrated Drop Probabilities:**
        A probability forecast is marked `probabilityCalibrationStatus: CALIBRATED` if and only if ALL five conditions are met simultaneously on frozen $\mathcal{D}_{\text{eval}}$:
        1. Sample Size: $M_{\text{eval}, h} \ge 30$ independent non-overlapping evaluation origins.
        2. Outcome Variance: Non-zero realized variance ($0 < \bar{y} < 1$).
        3. Bin Population Eligibility: At least 3 of the 5 bins contain $|B_b| \ge 5$.
        4. Positive Skill: $BSS_h = 1 - \frac{BS_h}{BS_{\text{climatology}}} > 0$.
        5. Expected Calibration Error: $\text{ECE}_h = \sum_{b=1}^B \frac{|B_b|}{M_{\text{eval}, h}} |\bar{p}_b - \bar{y}_b| \le 0.10$ (10%), evaluated across all non-empty bins.
      - *Numerical Worked Example (Reproducible Brier Score & ECE Evaluation):*
        Consider evaluation holdout on frozen $\mathcal{D}_{\text{eval}}$ with $M_{\text{eval}, h} = 40$ non-overlapping origins ($M \ge 30$, satisfying Criterion 1).
        All 40 individual forecast probabilities $\hat{p}_i$ and realized binary outcomes $y_i \in \{0, 1\}$ are fully specified:
        - **Bin 1 $[0.0, 0.2)$ ($|B_1| = 12$ observations):**
          - 1 drop: Obs 1 ($\hat{p}_1 = 0.15, y_1 = 1$). Squared error: $(0.15 - 1)^2 = 0.7225$.
          - 11 non-drops: Obs 2 ($\hat{p}_2 = 0.15, y_2 = 0$, SE $= 0.0225$); Obs 3–12 (10 points: $\hat{p}_i = 0.09, y_i = 0$, SE $= 10 \times (0.09 - 0)^2 = 0.0810$).
          - *Bin 1 Aggregates:* $\sum \hat{p} = 0.15 + 0.15 + 0.90 = 1.20 \implies \bar{p}_1 = 0.100000$. Realized drops $\sum y = 1 \implies \bar{y}_1 = 1/12 \approx 0.083333$.
          - *Bin 1 Error Sums:* Absolute error $|\bar{p}_1 - \bar{y}_1| = 0.016667$; weighted ECE $= \frac{12}{40} \times 0.016667 = 0.005000$. Bin 1 Squared Error Sum $\text{SSE}_1 = 0.7225 + 0.0225 + 0.0810 = 0.8260$.
        - **Bin 2 $[0.2, 0.4)$ ($|B_2| = 15$ observations):**
          - 4 drops: Obs 13–16 (4 points: $\hat{p}_i = 0.35, y_i = 1$, SE $= 4 \times (0.35 - 1)^2 = 4 \times 0.4225 = 1.6900$).
          - 11 non-drops: Obs 17–26 (10 points: $\hat{p}_i = 0.28, y_i = 0$, SE $= 10 \times 0.0784 = 0.7840$); Obs 27 ($\hat{p}_{27} = 0.30, y_{27} = 0$, SE $= (0.30 - 0)^2 = 0.0900$).
          - *Bin 2 Aggregates:* $\sum \hat{p} = 1.40 + 2.80 + 0.30 = 4.50 \implies \bar{p}_2 = 0.300000$. Realized drops $\sum y = 4 \implies \bar{y}_2 = 4/15 \approx 0.266667$.
          - *Bin 2 Error Sums:* Absolute error $|\bar{p}_2 - \bar{y}_2| = 0.033333$; weighted ECE $= \frac{15}{40} \times 0.033333 = 0.012500$. Bin 2 Squared Error Sum $\text{SSE}_2 = 1.6900 + 0.7840 + 0.0900 = 2.5640$.
        - **Bin 3 $[0.4, 0.6)$ ($|B_3| = 10$ observations):**
          - 6 drops: Obs 28–33 (6 points: $\hat{p}_i = 0.52, y_i = 1$, SE $= 6 \times (0.52 - 1)^2 = 6 \times 0.2304 = 1.3824$).
          - 4 non-drops: Obs 34–37 (4 points: $\hat{p}_i = 0.47, y_i = 0$, SE $= 4 \times (0.47 - 0)^2 = 4 \times 0.2209 = 0.8836$).
          - *Bin 3 Aggregates:* $\sum \hat{p} = 3.12 + 1.88 = 5.00 \implies \bar{p}_3 = 0.500000$. Realized drops $\sum y = 6 \implies \bar{y}_3 = 6/10 = 0.600000$.
          - *Bin 3 Error Sums:* Absolute error $|\bar{p}_3 - \bar{y}_3| = 0.100000$; weighted ECE $= \frac{10}{40} \times 0.100000 = 0.025000$. Bin 3 Squared Error Sum $\text{SSE}_3 = 1.3824 + 0.8836 = 2.2660$.
        - **Bin 4 $[0.6, 0.8)$ ($|B_4| = 3$ observations, non-empty sparse bin):**
          - 2 drops: Obs 38–39 (2 points: $\hat{p}_i = 0.72, y_i = 1$, SE $= 2 \times (0.72 - 1)^2 = 2 \times 0.0784 = 0.1568$).
          - 1 non-drop: Obs 40 ($\hat{p}_{40} = 0.66, y_{40} = 0$, SE $= (0.66 - 0)^2 = 0.4356$).
          - *Bin 4 Aggregates:* $\sum \hat{p} = 1.44 + 0.66 = 2.10 \implies \bar{p}_4 = 0.700000$. Realized drops $\sum y = 2 \implies \bar{y}_4 = 2/3 \approx 0.666667$.
          - *Bin 4 Error Sums:* Absolute error $|\bar{p}_4 - \bar{y}_4| = 0.033333$; weighted ECE contribution included $= \frac{3}{40} \times 0.033333 = 0.002500$. Bin 4 Squared Error Sum $\text{SSE}_4 = 0.1568 + 0.4356 = 0.5924$.
        - **Bin 5 $[0.8, 1.0]$ ($|B_5| = 0$ observations, empty bin):** Weighted ECE $= 0$; $\text{SSE}_5 = 0.0000$.
        - *Reconciliation & Criteria Evaluation:*
          1. **Sample Size:** $M_{\text{eval}, h} = 12 + 15 + 10 + 3 + 0 = 40 \ge 30 \implies$ **PASS**.
          2. **Outcome Variance:** Total drops $\sum y = 1 + 4 + 6 + 2 + 0 = 13 \implies \bar{y} = 13/40 = 0.325$. Since $0 < 0.325 < 1$, $BS_{\text{climatology}} = 0.325 \times (1 - 0.325) = 0.219375 > 0 \implies$ **PASS**.
          3. **Bin Population Eligibility Gate:** Exactly 3 bins (Bins 1, 2, 3) contain $\ge 5$ observations ($\sum_{b=1}^5 \mathbf{1}\{|B_b| \ge 5\} = 3 \ge 3$) $\implies$ **PASS**.
          4. **Reproducible Brier Score & Positive BSS:**
             - Total Sum of Squared Errors: $\text{SSE}_{\text{total}} = 0.8260 + 2.5640 + 2.2660 + 0.5924 + 0 = 6.2484$.
             - Mean Brier Score: $BS_h = \frac{6.2484}{40} = 0.156210$.
             - Brier Skill Score:
               $$BSS_h = 1 - \frac{BS_h}{BS_{\text{climatology}}} = 1 - \frac{0.156210}{0.219375} = 1 - 0.712068 = +0.287932 \quad (+28.79\%)$$
               Since $0.287932 > 0$, Criterion 4 ($BSS_h > 0$) strictly **PASSES**.
          5. **Expected Calibration Error:**
             $$\text{ECE}_h = 0.005000 + 0.012500 + 0.025000 + 0.002500 + 0.000000 = 0.045000 = 4.5\%$$
             Since $0.045000 \le 0.10$, Criterion 5 ($\text{ECE} \le 0.10$) strictly **PASSES**.
          - *Outcome:* All five criteria pass simultaneously. Status is marked `probabilityCalibrationStatus: CALIBRATED`. If any test produced $BSS_h \le 0$, `dropProbability` would be suppressed (`null`) with `UNCALIBRATED_METRIC_FAILURE`.
      - *Explicit Status Taxonomy:*
        - `UNCALIBRATED_SAMPLE_SIZE`: $M_{\text{eval}, h} < 30$.
        - `UNCALIBRATED_ZERO_VARIANCE`: $\bar{y} \in \{0, 1\}$, $BS_{\text{climatology}} = 0$.
        - `UNCALIBRATED_SPARSE_BINS`: Fewer than 3 bins with $|B_b| \ge 5$.
        - `UNCALIBRATED_METRIC_FAILURE`: $BSS_h \le 0$ OR $\text{ECE}_h > 0.10$.
        - `CALIBRATED`: All 5 criteria satisfied.
      - **Strict Decoupling & Partial Suppression:** Validated prediction interval coverage **does not imply calibrated drop probabilities**. If probability calibration fails for any reason above, `dropProbability` is strictly suppressed (`null`), while valid prediction intervals (Claim A) remain published in API and UI.
  - **UI Display When $N \ge 5$ But $M_h$ Uncalibrated:** Point forecast curve is displayed, but uncertainty fan bands are suppressed or rendered with an explicit uncalibrated warning label. They are never rendered as validated confidence bands.
- **Consequences:** Defensible uncertainty estimates; eliminates data leakage; prevents false claims of statistical calibration.

---

### ADR-06: Walk-Forward Benchmark Evaluation & Model Fallback
- **Status:** `APPROVED`
- **Context:** Time-series models must never be validated via shuffled cross-validation or deployed without outperforming persistence baselines.
- **Decision:**
  - Mandatory chronological walk-forward backtesting (expanding and rolling window) with zero future information leakage.
  - Track horizon-specific MAE, RMSE, and sMAPE across $h \in \{7, 14, 30\}$.
  - **Benchmark Rule:** Holt's Linear Trend model is selected if and only if $\text{MAE}_{\text{Holt}}(h) < \text{MAE}_{\text{Naive}}(h)$ on a minimum evaluation sample of $M_h \ge 5$. If Holt underperforms the Naive Drift benchmark ($Y_{T+h} = Y_T$), the engine automatically falls back to Naive.
- **Consequences:** Defends against overfitting; guarantees model simplicity when complex models do not add value.

---

### ADR-07: Factual Event Calendar vs. Empirical Effect Estimation
- **Status:** `APPROVED`
- **Context:** Retail promotional events cannot be assumed to cause price discounts without empirical evidence.
- **Decision:**
  - Create table `shopping_events` via Flyway `V1.23` storing factual calendar metadata (name, region, dates).
  - Implement `EmpiricalSeasonalityEstimator` comparing event windows against a 14-day pre-event baseline.
  - **Abstention & Multiple-Testing Rule:** Requires $M \ge 3$ historical occurrences for the category/region and a statistically significant reduction ($p \le 0.05$ with Benjamini-Hochberg FDR correction across categories and effect size $\Delta \ge 5\%$). Otherwise, zero downward adjustment is applied, and events appear strictly as visual calendar markers.
- **Consequences:** Protects users from deceptive sale expectations.

---

### ADR-08: Distribution-Grounded Simulation & Upward Price Exposure
- **Status:** `APPROVED`
- **Context:** Point forecasts cannot generate probability of a lower price. The term "downside risk" was misused to describe potential price increases.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01 (authorizing distribution-grounded simulation, upward price exposure terminology, and empirical ECDF calibration).
  1. **Drop Probability Calculation ($P(Y_{T+h} < P_{\text{current}})$):**
     - **Tier 1 ($M_{\text{calib}, h} \ge 30$ AND $M_{\text{eval}, h} \ge 30$):** Derived from empirical CDF of out-of-sample residuals on $\mathcal{D}_{\text{calib}}$, published if and only if passing the independent 5-criteria release gate on frozen $\mathcal{D}_{\text{eval}}$ ($M \ge 30, 0 < \bar{y} < 1, \ge 3$ bins with $\ge 5$ items, $BSS_h > 0, \text{ECE}_h \le 0.10$).
     - **Tier 2 ($M_{\text{calib}, h} \ge 10$ AND $M_{\text{eval}, h} \ge 10$, with at least one $< 30$):** Drop probability is **strictly suppressed** (`dropProbability = null`). Parametric Student's $t$ CDF estimates are strictly prohibited from generating drop probabilities or bypassing the independent holdout Brier/ECE release gate.
     - **Tier 3 ($M_{\text{calib}, h} < 10$ OR $M_{\text{eval}, h} < 10$):** Mandatory abstention (`dropProbability = null`). Status: `INSUFFICIENT_CALIBRATION_DATA`.
  2. **Probability Bounds:** $P_{\text{drop}} \in [0.0, 1.0]$.
  3. **Terminology Correction:** Term $\max(0, \hat{Y}_{T+h}^{95\%} - P_{\text{current}})$ is renamed to **Potential Upward Price Exposure** (financial risk of paying more by waiting).
  4. **Stockout Penalty Removal:** Universal `stock <= 3` penalty is removed; inventory weighting applies only when verified retailer stock velocity telemetry is present.
- **Consequences:** Grounded simulation metrics; accurate financial risk terminology.

---

### ADR-09: Purchase Timing Decision Taxonomy & Consumer Compatibility
- **Status:** `APPROVED`
- **Context:** Upgrading purchase timing to the v1.4 taxonomy (`BUY_NOW`, `WAIT`, `MONITOR`, `CONSIDER_ALTERNATIVE`) must preserve backward compatibility for 18 existing consumers of `PurchaseSignal`.
- **Decision:**
  - Retain `PurchaseSignal` enum with all legacy values: `BUY_NOW`, `GOOD_TIME`, `WAIT`, `NEUTRAL`, `INSUFFICIENT_DATA`.
  - Add new values to enum: `MONITOR` and `CONSIDER_ALTERNATIVE` (standardized; no informal abbreviations).
  - Expose a dedicated, non-breaking `timingDecision` object in API responses containing: state, confidence score, urgency, expected savings, and upward price exposure.
- **Consequences:** Seamless backward compatibility for legacy clients and rich decision data for v1.4 UI.

---

### ADR-10: Predictive Alert State Machine & Enforceable Outbox Recovery
- **Status:** `APPROVED`
- **Context:** Notification dispatch requires resilient delivery guarantees, safe worker claiming, and enforceable recovery precedence without bypass.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01 (authorizing Flyway `V1.25`, due-time worker claiming with valid PostgreSQL clause ordering, and deterministic sweeper lease recovery precedence).
  - Implement full alert lifecycle in Flyway `V1.25`:
    - States: `PENDING`, `DELIVERING`, `DELIVERED`, `SUPERSEDED`, `EXPIRED`, `FAILED`.
  - **Delivery Guarantee:** Strictly **At-Least-Once Delivery**. Duplicate delivery remains possible during crash windows when downstream providers lack idempotency support.
  - **Total Attempts Specification:** Exactly **3 total delivery attempts** (1 initial attempt + at most 2 retries). `attempt_count` increments atomically at worker claim.
  - **Worker Claim Restriction & Due-Time Eligibility:** Workers claim **only `PENDING` records that are currently due (`scheduled_for IS NULL OR scheduled_for <= NOW()`)** using valid PostgreSQL clause ordering (`LIMIT 1 FOR UPDATE SKIP LOCKED`). A `NULL` scheduling timestamp (`scheduled_for IS NULL`) explicitly designates immediate eligibility upon initial creation without delayed scheduling; `scheduled_for <= NOW()` designates that any backoff delay has elapsed. Workers are strictly prohibited from directly claiming expired `DELIVERING` records or claiming future-scheduled retries before their due timestamp:
    ```sql
    -- Canonical Worker Claim Query (Valid PostgreSQL clause ordering: LIMIT before FOR UPDATE)
    SELECT *
    FROM predictive_alert_outbox
    WHERE status = 'PENDING'
      AND (scheduled_for IS NULL OR scheduled_for <= NOW())
    ORDER BY created_at ASC
    LIMIT 1
    FOR UPDATE SKIP LOCKED;

    -- Atomic Worker Claim & Lease Transition
    UPDATE predictive_alert_outbox
    SET status = 'DELIVERING',
        leased_until = NOW() + INTERVAL '5 minutes',
        attempt_count = attempt_count + 1
    WHERE id = (
        SELECT id FROM predictive_alert_outbox
        WHERE status = 'PENDING'
          AND (scheduled_for IS NULL OR scheduled_for <= NOW())
        ORDER BY created_at ASC
        LIMIT 1
        FOR UPDATE SKIP LOCKED
    )
    RETURNING *;
    ```
  - **Exclusive Recovery Sweeper Precedence:** A background sweeper exclusively owns lease recovery (`status = 'DELIVERING' AND leased_until < NOW()`). It executes checks in deterministic order:
    1. *Check Expiration:* If `created_at + INTERVAL '24 hours' < NOW()`, transition to `EXPIRED`.
    2. *Check Superseding:* If underlying forecast shifted $\ge 3\%$ OR purchase timing signal changed, transition to `SUPERSEDED`.
    3. *Retry Eligibility:* If still valid (not expired, not superseded) and `attempt_count < 3`, transition back to `PENDING` with exponential backoff (`scheduled_for = NOW() + backoff`).
    4. *Terminal Failure:* If `attempt_count >= 3`, transition to `FAILED` with `failure_reason = 'MAX_ATTEMPTS_EXCEEDED'`.
  - **Idempotency Key:** `idem_alert_{alert_id}_{forecast_cycle_id}_{channel}` remains immutable across all 3 attempts. When supported by provider, downstream deduplication prevents duplicate messages.
  - **Failure Classification:**
    - Retryable: 429, 500, 502, 503, 504, connect/read timeout.
    - Terminal: 400, 401, 403, 404, 422. Transition immediately to `FAILED` with `failure_reason = 'TERMINAL_ERROR'`; no retries.
- **Consequences:** Resilient alert delivery without race conditions; strictly enforceable recovery precedence.

---

### ADR-11: Normalized Structured Shopping Plans & Canonical Lifecycles
- **Status:** `APPROVED`
- **Context:** Shopping plans require relational integrity and unambiguous terminal state resolution.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01 (authorizing normalized Flyway `V1.26` tables, canonical API enums, and BOLA security isolation).
  - Introduce normalized tables via Flyway `V1.26`: `shopping_plans` and `shopping_plan_items`.
  - **Canonical Domain & API Enums (Stakeholder Approved):**
    - **Plan Statuses (`shopping_plans.status`):** `DRAFT`, `ACTIVE`, `PAUSED`, `ARCHIVED`, `COMPLETED`.
    - **Item Statuses (`shopping_plan_items.status`):** `PENDING_PRICE_DROP`, `BUY_NOW_RECOMMENDED`, `PURCHASED`, `REMOVED`.
  - **Frontend Mapping & Semantic Discrepancy Resolution:**
    - Frontend presentation labels must map explicitly to canonical API values.
    - **Unresolved Semantic Mappings (Recorded without Silent Equivalence):**
      - `CANCELLED` (frontend) versus `ARCHIVED` (ADR-11).
      - `REJECTED` (frontend) versus `REMOVED` (ADR-11).
      - These statuses must **not** be silently equated; explicit state transitions and UI mapping logic must be formalized during WU-09/WU-14.
  - **Missing Endpoint Requirement:**
    - `POST /api/v1/shopping-plans/{id}/recalculate`: Recorded as an implementation requirement for backend `ShoppingPlanController` (WU-09) and frontend `apiService` (WU-14).
  - **Canonical Shopping Plan Lifecycle (`shopping_plans.status`):**
    - States: `DRAFT`, `ACTIVE`, `PAUSED`, `ARCHIVED`, `COMPLETED`.
    - Valid Transitions:
      - `DRAFT` $\to$ `ACTIVE`, `ARCHIVED`
      - `ACTIVE` $\to$ `PAUSED`, `COMPLETED`, `ARCHIVED`
      - `PAUSED` $\to$ `ACTIVE`, `ARCHIVED`
      - `COMPLETED` $\to$ `ARCHIVED`
      - `ARCHIVED` is terminal.
  - **Canonical Shopping Plan Item Lifecycle (`shopping_plan_items.status`):**
    - States: `PENDING_PRICE_DROP`, `BUY_NOW_RECOMMENDED`, `PURCHASED`, `REMOVED`.
    - Valid Transitions:
      - `PENDING_PRICE_DROP` $\to$ `BUY_NOW_RECOMMENDED`, `REMOVED`
      - `BUY_NOW_RECOMMENDED` $\to$ `PURCHASED`, `PENDING_PRICE_DROP`, `REMOVED`
      - `PURCHASED` and `REMOVED` are terminal.
  - **Multi-Item & Terminal State Resolution:**
    - When 1 of $K$ items is purchased, the plan remains in `ACTIVE`.
    - **All-Purchased Rule:** When all $K$ items reach terminal states (`PURCHASED` or `REMOVED`) with at least 1 `PURCHASED`, plan transitions automatically to `COMPLETED`.
    - **All-Removed Rule:** When all $K$ items reach `REMOVED`, the plan has no actionable or purchased items; it transitions automatically to `ARCHIVED`.
    - **Manual Completion:** Permitted strictly from state `ACTIVE` (`ACTIVE` $\to$ `COMPLETED`).
    - **Archiving:** Permitted from `DRAFT`, `ACTIVE`, `PAUSED`, or `COMPLETED`.
  - **Authorization:** Strict Broken Object Level Authorization (BOLA): `shopping_plans.user_id` must match authenticated `SecurityContext.getCurrentUserId()`. Items inherit security from their parent plan.
- **Consequences:** Referential integrity; unambiguous terminal state handling; BOLA isolation.

---

### ADR-12: Post-V1.20 Database Migration Inventory & Guarded Image Rollback
- **Status:** `APPROVED`
- **Context:** Database migrations must separate schema DDL from data patches. Image repair must be guarded against ambiguous natural keys and support selective rollback.
- **Decision:**
  - Formally approved by stakeholder on 2026-12-01 (authorizing migration inventory V1.21–V1.26 and guarded V1.22 image repair without destructive user table modifications).
  - **Migration Inventory:**
    - `V1.21__create_price_observations_table.sql` (Discrete observation schema DDL)
    - `V1.22__patch_catalog_product_image_urls.sql` (Guarded catalog image repair data patch)
    - `V1.23__create_shopping_events_table.sql` (Seasonality event metadata)
    - `V1.24__create_price_forecast_evaluations_table.sql` (Forecast evaluation tracking)
    - `V1.25__create_predictive_alerts_schema.sql` (Predictive alerts & outbox schema)
    - `V1.26__create_structured_shopping_plans_tables.sql` (Normalized shopping plans & items)
  - **Safe Image Repair Policy (`V1.22`):**
    - Creates audit table recording **only rows actually modified**:
      ```sql
      CREATE TABLE catalog_image_repair_audit_v1_22 (
          product_id UUID PRIMARY KEY REFERENCES products(id) ON DELETE CASCADE,
          original_image_url TEXT,
          replacement_image_url TEXT NOT NULL,
          patched_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
      );
      ```
    - **Ambiguity Policy:** Pre-migration query checks `(LOWER(TRIM(name)), LOWER(TRIM(brand)))`. If duplicates exist, **ambiguous products are skipped, logged in `catalog_image_repair_unresolved_v1_22`, and the migration continues with unambiguous records**.
    - Patches **only** rows where `image_url` is `NULL`, empty, or matching known placeholder patterns (`via.placeholder.com`, `placeholder`, `default-product`).
    - Curated external HTTPS photo URLs (42 products) and legitimate custom URLs are **preserved**. Broken/placeholder URLs for the 210 products with verified local SVGs are updated to `/products/{slug}.svg`.
    - **Value-Guarded Selective Rollback:** Restores only rows modified by `V1.22` where current URL still equals `replacement_image_url`:
      ```sql
      UPDATE products p 
      SET image_url = b.original_image_url 
      FROM catalog_image_repair_audit_v1_22 b 
      WHERE p.id = b.product_id
        AND p.image_url = b.replacement_image_url;
      ```
    - *Guarantee Qualification:* This check prevents overwriting modifications where `image_url != replacement_image_url`. However, it is an optimistic value check, not an absolute proof of zero intervening mutations (e.g. an edit made and later reverted to the replacement URL). Absolute concurrency detection would require row-versioning (`row_version INT`), which is not present in the current `products` schema.
    - **Ordering Precedence:** WU-02's dependency on WU-01 is **Flyway version ordering precedence**, not a functional schema dependency.
- **Consequences:** Reversible data patch; protects subsequent staff edits; prevents multi-row corruption.

---

### ADR-13: UI Revamp Parallelization, Fixtures & 3D Centerpiece Fallback
- **Status:** `APPROVED`
- **Context:** UI development must proceed without backend blockers, while protected system files remain untouched and bundle bloat is prevented.
- **Decision:**
  - Pre-approved baseline confirmed. UI components develop against local mock fixtures (`DEMO_PREDICTION_FIXTURE`).
  - **Stakeholder Decision on WU-12 (3D Candidate Review):** Stakeholder selected **Option B (3D Candidate Review)** on 2026-12-01:
    - Authorizes candidate evaluation and benchmarking for `three` and `@react-three/fiber` under the 15 KB route-growth budget.
    - This approval authorizes evaluation and benchmarking, not automatic dependency installation, production adoption, or removal of the existing 2D fallback.
    - Retain the separate 2D centerpiece fallback (`Intelligence2DFallbackCenterpiece.tsx`) until a candidate passes evaluation.
  - **Mandatory Watermark:** Views rendering mock data display a prominent amber badge: *"Simulated Demonstration Data — Non-Production"*.
  - **Production Non-Fallback Rule:** Production APIs require genuine data; if unavailable, render explicit `INSUFFICIENT_DATA` state. Silent fallbacks to mock data are strictly prohibited.
  - **3D Bundle Budget Target, Measurement Procedure & Landing Page Decoupling:**
    - The **15 KB gzipped budget target** applies strictly to **initial/non-3D route bundle growth** (dynamic import loader stubs on the landing page bundle).
    - The candidate 3D library (Three.js / R3F / Drei) is isolated in a separate, lazy-loaded vendor chunk loaded only when the canvas mounts. The figure of **140–180 KB gzipped** for this chunk is explicitly designated as an **unverified planning estimate** pending build measurement.
    - **Reproducible Production-Build Measurement Procedure:**
      To ensure reproducible bundle measurements across environments:
      - **Fixed Runtime Environment:** Identical Node.js LTS version (v20.x or v22.x) and clean OS build environment (CI runner or clean local workspace).
      - **Locked Dependencies:** Identical `package-lock.json` baseline, with modifications strictly limited to explicitly approved candidate 3D packages (`three`, `@types/three`, `@react-three/fiber`, `@react-three/drei`).
      - **Identical Build Configuration & Compression:** Vite production build using `vite.config.ts` executed with standard Gzip level 9 compression reporting:
        ```bash
        npx vite build --report-compressed-size
        ```
      - **Separate Metric Reporting in Release Manifests:**
        Inspect generated chunks in `frontend/dist/assets/`:
        1. *Initial Landing-Route Compressed Size:* Sum of gzipped byte sizes for initial route entry assets (`index-[hash].js`, `LandingPage-[hash].js`, and initial entry CSS).
        2. *Lazy-Loaded 3D Vendor Chunk Compressed Size:* Gzipped byte size of the isolated dynamic vendor chunk (`vendor-three-[hash].js`).
        These two figures must be **reported separately** in release verification manifests; they must not be conflated into a single metric.
    - **Baseline Comparison for Initial-Route Growth Budget:**
      The baseline comparison is established by compiling the clean `develop` baseline landing route without the 3D dynamic import loader stub under identical build conditions:
      $$\Delta \text{Initial} = \text{Initial}_{\text{candidate}} - \text{Initial}_{\text{baseline}}$$
      The net initial-route growth $\Delta \text{Initial}$ must not exceed the **15 KB gzipped limit**.
    - **2D Centerpiece Fallback & Protected Ambient Isolation:**
      If candidate 3D dependencies are rejected during dependency review, **UI-04 proceeds immediately using a high-fidelity 2D interactive canvas/SVG intelligence centerpiece**. The 2D fallback is implemented as a **completely separate component** (`Intelligence2DFallbackCenterpiece.tsx`) and **does not modify or touch any protected ambient file**. Landing-page delivery is **not** dependent on approval of 3D dependencies.
  - **Protected Files Integrity:** [`AmbientBackground.tsx`](file:///D:/PricePilot/frontend/src/components/ambient/AmbientBackground.tsx), [`ambientBackground.ts`](file:///D:/PricePilot/frontend/src/components/ambient/ambientBackground.ts), and [`ambientBackground.test.ts`](file:///D:/PricePilot/frontend/src/components/ambient/ambientBackground.test.ts) remain 100% byte-for-byte identical. The unused variable warning in `ambientBackground.ts:274` is suppressed via scoped rules in `eslint.config.js`.
- **Consequences:** High-velocity frontend progress; strict protection of system invariants; guaranteed landing page delivery without 3D dependency blockers.

---

### ADR-14: Automated Price Collection Source Selection (Mock vs. Commercial API)
- **Status:** `APPROVED (Option A — Offline Deterministic Mock Feed)`
- **Context:** Automated price collection requires an authoritative decision on data ingestion infrastructure for v1.4.
- **Decision:**
  - **APPROVED: Option A — Offline Deterministic Mock Feed** (Confirmed by stakeholder on 2026-12-01).
  - Development, CI and automated testing may use deterministic synthetic observations generated via `DeterministicMockFeedAdapter`.
  - **No commercial provider integration is authorized.**
  - **No Rainforest API credentials, subscriptions, or external collection are authorized.**
  - **Production Non-Substitution Invariant:** Production must not silently substitute synthetic observations for live market prices. When verified observations are unavailable, the system must return the appropriate insufficient-data/unavailable state (`INSUFFICIENT_DATA`).
  - **Future Scope Boundary:** Any future commercial collection provider requires a new explicit stakeholder decision.
- **Consequences:** Eliminates external subscription costs and third-party API dependencies; enforces complete data honesty in production.

---

### ADR-15: Statistical Forecasting Host Service Location (Java 21 vs. Python)
- **Status:** `APPROVED (Option A — Native Spring Boot Java 21 Engine)`
- **Context:** Statistical price forecasting execution requires an authoritative service boundary decision.
- **Decision:**
  - **APPROVED: Option A — Native Spring Boot Java 21 forecasting engine** (Confirmed by stakeholder on 2026-12-01).
  - Forecast calculations belong in the authoritative Java backend (`backend`).
  - The Python FastAPI service (`pricepilot-ai`) retains its existing AI assistant/inference responsibilities.
  - **Do not migrate existing Python AI functionality as part of this decision-record update.**
  - Spring Boot implements SES, Holt's linear trend, and non-parametric ECDF calibration in-process, co-located with PostgreSQL, targeting sub-5ms evaluation latency without cross-service network hops.
- **Consequences:** High throughput and low latency; simplified operational deployment topology; zero HTTP serialization overhead for forecast evaluations.

---

### ADR-16: Conversational AI Chatbot Scope Deferral
- **Status:** `APPROVED`
- **Context:** Chatbot streaming (AI-03), tools (AI-04/05), memory (AI-06), grounding (AI-07), and UI (AI-09) carry high release risk.
- **Decision:** All conversational AI chatbot work is formally deferred post-v1.4. Existing uncommitted AI-03 files are preserved as-is. Structured shopping plans (Phase 9) and recommendations visualization (UI-07) proceed as deterministic non-chatbot features.
- **Consequences:** Eliminates release blockers; protects v1.4 predictive intelligence focus.

---

### ADR-17: Simulated Data Backend Isolation Policy
- **Status:** `APPROVED`
- **Context:** Simulated observations must never be conflated with genuine historical observations in production analytical calculations.
- **Decision:**
  - **Authoritative Backend Eligibility Predicate:** Only observations satisfying:
    $$\text{provenance\_type} \neq \text{'SIMULATED'} \quad \text{AND} \quad \text{verification\_status} = \text{'VERIFIED'}$$
    are eligible for production calculations.
  - **Enforcement Points:**
    - Repositories: Queries fetching series for forecasting/analytics include `AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED'`.
    - Production Profile Guard: `pricepilot.collection.mock-enabled=false` in `application-production.yml`.
    - Threshold Exclusion: Simulated records count for 0 toward genuine observation count $N$ and eligible residual count $M_h$.
    - Production Abstention: When eligible genuine observations are insufficient ($N < 3$), production APIs return `INSUFFICIENT_DATA`. They never fall back to simulated records.
    - `OFFLINE_SNAPSHOT` records are eligible **only** if they satisfy `verification_status = 'VERIFIED'` and meet applicable freshness constraints.
- **Consequences:** Mathematically and architecturally prevents fake predictive intelligence in production.
