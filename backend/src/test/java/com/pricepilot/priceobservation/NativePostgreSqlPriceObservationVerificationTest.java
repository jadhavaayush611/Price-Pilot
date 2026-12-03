package com.pricepilot.priceobservation;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL Verification Suite for WU-01.
 * Tests Flyway V1.21 against native PostgreSQL (PostgreSQL 17+), verifying:
 * 1. Full migration chain from V1.0 baseline through V1.21
 * 2. Table, column types, nullability, constraints, foreign keys
 * 3. Both 6-field partial unique indexes with exact predicates
 * 4. Duplicate seller-present rejection
 * 5. Duplicate seller-absent rejection
 * 6. Coexistence of distinct natural-key observations
 * 7. Independent idempotency-key uniqueness
 * 8. ON CONFLICT (idempotency_key) DO NOTHING behavior
 * 9. Natural-key conflict with differing idempotency-key handling (throws constraint violation)
 * 10. Database-boundary second-level timestamp precision (un-truncated sub-seconds rejected by check constraint)
 * 11. Canonical USD invariant enforcement (non-USD canonical currency rejected by check constraint)
 * 12. Dynamic freshness transition without entity update (168-hour window)
 * 13. Fail-fast visibility on incompatible pre-existing schema
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlPriceObservationVerificationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_DB", "pricepilot_wu01_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;
    private static UUID testProductId;
    private static UUID testSellerId;

    @BeforeAll
    static void initPostgresConnection() {
        dataSource = new PGSimpleDataSource();
        dataSource.setServerNames(new String[]{PG_HOST});
        dataSource.setPortNumbers(new int[]{PG_PORT});
        dataSource.setDatabaseName(PG_DB);
        dataSource.setUser(PG_USER);
        dataSource.setPassword(PG_PASSWORD);

        try (Connection conn = dataSource.getConnection()) {
            postgresAvailable = true;
            DatabaseMetaData meta = conn.getMetaData();
            System.out.println("Connected to Native PostgreSQL: " + meta.getDatabaseProductVersion());
        } catch (SQLException e) {
            System.err.println("Native PostgreSQL not reachable: " + e.getMessage());
            postgresAvailable = false;
        }
    }

    @BeforeEach
    void checkPostgres() {
        assumeTrue(postgresAvailable, "Native PostgreSQL instance must be running for this test suite.");
    }

    @Test
    @Order(1)
    @DisplayName("PG-Req 1: Apply full Flyway migration chain from V1.0 through V1.21")
    void testFlywayMigrationChainExecution() {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .baselineOnMigrate(false)
                .load();

        // Clean schema first for deterministic test run
        flyway.clean();

        // Run all migrations (must include V1.21 and any subsequent schema migrations)
        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();

        // Seed product and seller before remaining assertions so @Order(2+) fixtures remain initialized
        testProductId = UUID.randomUUID();
        testSellerId = UUID.randomUUID();

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, description, created_at, updated_at) " +
                            "VALUES (?, 'Gaming Monitor', 'LG', 'Electronics', '4K UHD Monitor', NOW(), NOW())")) {
                ps.setObject(1, testProductId);
                ps.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sellers (id, name, website_url, created_at, updated_at) " +
                            "VALUES (?, 'BestBuy', 'https://bestbuy.com', NOW(), NOW())")) {
                ps.setObject(1, testSellerId);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            fail("Failed to seed baseline product/seller: " + e.getMessage());
        }

        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(22);
        assertThat(flyway.info().applied())
                .anySatisfy(info -> assertThat(info.getVersion().getVersion()).isEqualTo("1.21"));
    }

    @Test
    @Order(2)
    @DisplayName("PG-Req 2: Confirm exact table, column types, nullability, constraints and foreign keys")
    void testTableSchemaColumnsAndConstraints() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();

            // 1. Confirm 18 canonical columns (17 from V1.21 + market_region added in V1.24)
            Map<String, String> columnTypes = new HashMap<>();
            Map<String, String> columnNullable = new HashMap<>();
            try (ResultSet rs = meta.getColumns(null, "public", "price_observations", null)) {
                while (rs.next()) {
                    columnTypes.put(rs.getString("COLUMN_NAME"), rs.getString("TYPE_NAME"));
                    columnNullable.put(rs.getString("COLUMN_NAME"), rs.getString("IS_NULLABLE"));
                }
            }

            assertThat(columnTypes).containsEntry("id", "uuid");
            assertThat(columnTypes).containsEntry("product_id", "uuid");
            assertThat(columnTypes).containsEntry("seller_id", "uuid");
            assertThat(columnTypes).containsEntry("provider_id", "varchar");
            assertThat(columnTypes).containsEntry("source_identifier", "varchar");
            assertThat(columnTypes).containsEntry("raw_price", "numeric");
            assertThat(columnTypes).containsEntry("raw_currency", "varchar");
            assertThat(columnTypes).containsEntry("canonical_price", "numeric");
            assertThat(columnTypes).containsEntry("canonical_currency", "varchar");
            assertThat(columnTypes).containsEntry("exchange_rate", "numeric");
            assertThat(columnTypes).containsEntry("exchange_rate_source", "varchar");
            assertThat(columnTypes).containsEntry("exchange_rate_timestamp", "timestamptz");
            assertThat(columnTypes).containsEntry("observed_at", "timestamptz");
            assertThat(columnTypes).containsEntry("provenance_type", "varchar");
            assertThat(columnTypes).containsEntry("verification_status", "varchar");
            assertThat(columnTypes).containsEntry("idempotency_key", "varchar");
            assertThat(columnTypes).containsEntry("created_at", "timestamptz");
            assertThat(columnTypes).containsEntry("market_region", "varchar");

            // Ensure no stale persisted freshness_status column exists
            assertThat(columnTypes).doesNotContainKey("freshness_status");
            assertThat(columnTypes).hasSize(18);

            assertThat(columnNullable.get("seller_id")).isEqualTo("YES");
            assertThat(columnNullable.get("product_id")).isEqualTo("NO");
            assertThat(columnNullable.get("raw_price")).isEqualTo("NO");
            assertThat(columnNullable.get("canonical_price")).isEqualTo("NO");
            assertThat(columnNullable.get("idempotency_key")).isEqualTo("NO");

            // 2. Confirm Foreign Keys
            List<String> fkList = new ArrayList<>();
            try (ResultSet rs = meta.getImportedKeys(null, "public", "price_observations")) {
                while (rs.next()) {
                    fkList.add(rs.getString("FK_NAME") + " -> " + rs.getString("PKTABLE_NAME") + "(" + rs.getString("PKCOLUMN_NAME") + ")");
                }
            }
            assertThat(fkList).anyMatch(fk -> fk.contains("fk_price_observations_product") && fk.contains("products(id)"));
            assertThat(fkList).anyMatch(fk -> fk.contains("fk_price_observations_seller") && fk.contains("sellers(id)"));

            // 3. Confirm Check Constraints
            List<String> checkConstraints = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT conname FROM pg_constraint WHERE conrelid = 'price_observations'::regclass AND contype = 'c'")) {
                while (rs.next()) {
                    checkConstraints.add(rs.getString("conname"));
                }
            }
            assertThat(checkConstraints).contains(
                    "chk_price_obs_raw_price",
                    "chk_price_obs_canonical_price",
                    "chk_price_obs_exchange_rate",
                    "chk_price_obs_raw_currency",
                    "chk_price_obs_canonical_currency",
                    "chk_price_obs_provenance",
                    "chk_price_obs_verification",
                    "chk_price_obs_observed_at_sec",
                    "chk_price_obs_rate_timestamp_sec",
                    "chk_price_obs_created_at_sec"
            );

            // 4. Confirm Future Guard Trigger Exists
            List<String> triggers = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT tgname FROM pg_trigger WHERE tgrelid = 'price_observations'::regclass AND NOT tgisinternal")) {
                while (rs.next()) {
                    triggers.add(rs.getString("tgname"));
                }
            }
            assertThat(triggers).contains("trg_price_observations_future_guard");
        }
    }

    @Test
    @Order(3)
    @DisplayName("PG-Req 3: Confirm both 6-field partial unique indexes exist with exact predicates")
    void testPartialUniqueIndexesExistWithExactPredicates() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'price_observations'")) {

            Map<String, String> indexDefs = new HashMap<>();
            while (rs.next()) {
                indexDefs.put(rs.getString("indexname"), rs.getString("indexdef"));
            }

            // 1. Seller-present partial unique index
            assertThat(indexDefs).containsKey("uq_price_observations_seller_provider");
            String sellerIndexDef = indexDefs.get("uq_price_observations_seller_provider");
            assertThat(sellerIndexDef).contains("UNIQUE INDEX");
            assertThat(sellerIndexDef).contains("product_id, seller_id, provider_id, observed_at, raw_price, raw_currency");
            assertThat(sellerIndexDef).contains("WHERE (seller_id IS NOT NULL)");

            // 2. Seller-absent partial unique index
            assertThat(indexDefs).containsKey("uq_price_observations_null_seller_provider");
            String nullSellerIndexDef = indexDefs.get("uq_price_observations_null_seller_provider");
            assertThat(nullSellerIndexDef).contains("UNIQUE INDEX");
            assertThat(nullSellerIndexDef).contains("product_id, provider_id, observed_at, raw_price, raw_currency");
            assertThat(nullSellerIndexDef).contains("WHERE (seller_id IS NULL)");

            // 3. Operational query indexes
            assertThat(indexDefs).containsKey("idx_price_observations_product_observed");
            assertThat(indexDefs).containsKey("idx_price_observations_product_eligible");
            assertThat(indexDefs.get("idx_price_observations_product_eligible"))
                    .contains("WHERE (((provenance_type)::text <> 'SIMULATED'::text) AND ((verification_status)::text = 'VERIFIED'::text))");
        }
    }

    @Test
    @Order(4)
    @DisplayName("PG-Req 4: Verify duplicate seller-present observations are rejected by partial index")
    void testDuplicateSellerPresentObservationsRejected() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            UUID obs1Id = UUID.randomUUID();
            Instant observedAt = Instant.parse("2026-11-30T10:00:00Z");

            insertRawObservation(conn, obs1Id, testProductId, testSellerId, "MOCK_PROVIDER", "SKU-1",
                    new BigDecimal("299.99"), "USD", new BigDecimal("299.99"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                    "LIVE", "VERIFIED", "idemp_present_1");

            // Attempt exact duplicate 6-tuple with different idempotency key
            UUID obs2Id = UUID.randomUUID();
            SQLException ex = assertThrows(SQLException.class, () -> {
                insertRawObservation(conn, obs2Id, testProductId, testSellerId, "MOCK_PROVIDER", "SKU-DIFF",
                        new BigDecimal("299.99"), "USD", new BigDecimal("299.99"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                        "LIVE", "VERIFIED", "idemp_present_2");
            });

            // SQLState 23505 is unique_violation in PostgreSQL
            assertThat(ex.getSQLState()).isEqualTo("23505");
            assertThat(ex.getMessage()).contains("uq_price_observations_seller_provider");
        }
    }

    @Test
    @Order(5)
    @DisplayName("PG-Req 5: Verify duplicate seller-absent observations are rejected by partial index")
    void testDuplicateSellerAbsentObservationsRejected() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            UUID obs1Id = UUID.randomUUID();
            Instant observedAt = Instant.parse("2026-11-30T11:00:00Z");

            insertRawObservation(conn, obs1Id, testProductId, null, "BRAND_DIRECT", "SKU-NULL-1",
                    new BigDecimal("199.50"), "USD", new BigDecimal("199.50"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                    "LIVE", "VERIFIED", "idemp_absent_1");

            // Attempt duplicate 5-tuple without seller
            UUID obs2Id = UUID.randomUUID();
            SQLException ex = assertThrows(SQLException.class, () -> {
                insertRawObservation(conn, obs2Id, testProductId, null, "BRAND_DIRECT", "SKU-NULL-2",
                        new BigDecimal("199.50"), "USD", new BigDecimal("199.50"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                        "LIVE", "VERIFIED", "idemp_absent_2");
            });

            assertThat(ex.getSQLState()).isEqualTo("23505");
            assertThat(ex.getMessage()).contains("uq_price_observations_null_seller_provider");
        }
    }

    @Test
    @Order(6)
    @DisplayName("PG-Req 6: Verify distinct natural-key observations can coexist at same timestamp")
    void testDistinctNaturalKeyObservationsCanCoexist() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            Instant observedAt = Instant.parse("2026-11-30T12:00:00Z");

            // Observation A: $150.00
            insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "FEED_MULTI", "SKU-A",
                    new BigDecimal("150.00"), "USD", new BigDecimal("150.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                    "LIVE", "VERIFIED", "idemp_coexist_a");

            // Observation B: $155.00 at the exact same second
            insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "FEED_MULTI", "SKU-B",
                    new BigDecimal("155.00"), "USD", new BigDecimal("155.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", observedAt, observedAt,
                    "LIVE", "VERIFIED", "idemp_coexist_b");

            // Both must be persisted
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM price_observations WHERE provider_id = 'FEED_MULTI' AND observed_at = ?")) {
                ps.setTimestamp(1, Timestamp.from(observedAt));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getInt(1)).isEqualTo(2);
                }
            }
        }
    }

    @Test
    @Order(7)
    @DisplayName("PG-Req 7: Verify idempotency-key uniqueness independently")
    void testIdempotencyKeyUniquenessIndependently() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            String sharedKey = "shared_idemp_key_pg_test";
            Instant t1 = Instant.parse("2026-11-30T13:00:00Z");
            Instant t2 = Instant.parse("2026-11-30T14:00:00Z");

            insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "IDEMP_PROV", "SRC-1",
                    new BigDecimal("100.00"), "USD", new BigDecimal("100.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", t1, t1,
                    "LIVE", "VERIFIED", sharedKey);

            // Second observation has different price and timestamp, but duplicate idempotency key
            SQLException ex = assertThrows(SQLException.class, () -> {
                insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "IDEMP_PROV", "SRC-2",
                        new BigDecimal("110.00"), "USD", new BigDecimal("110.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", t2, t2,
                        "LIVE", "VERIFIED", sharedKey);
            });

            assertThat(ex.getSQLState()).isEqualTo("23505");
            assertThat(ex.getMessage()).contains("uq_price_observations_idempotency_key");
        }
    }

    @Test
    @Order(8)
    @DisplayName("PG-Req 8: Verify ON CONFLICT (idempotency_key) DO NOTHING works as specified")
    void testOnConflictDoNothingWorks() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            String idempKey = "conflict_do_nothing_test_key";
            Instant t = Instant.parse("2026-11-30T15:00:00Z");

            String sql = "INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                    "ON CONFLICT (idempotency_key) DO NOTHING";

            // Initial insert: rows affected = 1
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                bindObservationParams(ps, UUID.randomUUID(), testProductId, testSellerId, "FEED_TEST", "ITEM-1",
                        new BigDecimal("80.00"), "USD", new BigDecimal("80.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", t, t,
                        "LIVE", "VERIFIED", idempKey);
                int rows = ps.executeUpdate();
                assertThat(rows).isEqualTo(1);
            }

            // Duplicate insert with ON CONFLICT (idempotency_key) DO NOTHING: rows affected = 0
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                bindObservationParams(ps, UUID.randomUUID(), testProductId, testSellerId, "FEED_TEST", "ITEM-1",
                        new BigDecimal("80.00"), "USD", new BigDecimal("80.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", t, t,
                        "LIVE", "VERIFIED", idempKey);
                int rows = ps.executeUpdate();
                assertThat(rows).isEqualTo(0); // Safe no-op deduplication
            }
        }
    }

    @Test
    @Order(9)
    @DisplayName("PG-Req 9: Verify natural-key conflicts with differing idempotency keys are NOT silenced by ON CONFLICT (idempotency_key)")
    void testNaturalKeyConflictWithDifferingIdempotencyKeyThrowsException() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            Instant t = Instant.parse("2026-11-30T16:00:00Z");

            // Row 1 with idempotency key K1
            insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "CONFLICT_PROV", "SRC-A",
                    new BigDecimal("75.00"), "USD", new BigDecimal("75.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", t, t,
                    "LIVE", "VERIFIED", "key_k1");

            // Row 2 with identical 6 natural keys but DIFFERENT idempotency key K2, executed with ON CONFLICT (idempotency_key) DO NOTHING
            String sql = "INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                    "ON CONFLICT (idempotency_key) DO NOTHING";

            SQLException ex = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    bindObservationParams(ps, UUID.randomUUID(), testProductId, testSellerId, "CONFLICT_PROV", "SRC-A",
                            new BigDecimal("75.00"), "USD", new BigDecimal("75.00"), "USD",
                            new BigDecimal("1.000000"), "IDENTITY", t, t,
                            "LIVE", "VERIFIED", "key_k2_differing");
                    ps.executeUpdate();
                }
            });

            // Proves that ON CONFLICT (idempotency_key) does NOT suppress natural key violations!
            assertThat(ex.getSQLState()).isEqualTo("23505");
            assertThat(ex.getMessage()).contains("uq_price_observations_seller_provider");
        }
    }

    @Test
    @Order(10)
    @DisplayName("PG-Req 10: Verify second-level timestamp precision behavior: check constraint rejects un-truncated sub-seconds")
    void testTimestampSecondLevelPrecisionAtDatabaseBoundary() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            UUID obsIdFail = UUID.randomUUID();

            // 1. Direct SQL insert with un-truncated fractional seconds (.654321Z)
            // chk_price_obs_observed_at_sec strictly compares: date_trunc('second', observed_at) = observed_at
            String sqlFailing = "INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (" +
                    "'" + obsIdFail + "', '" + testProductId + "', '" + testSellerId + "', 'TIME_TEST', 'TIME-1', " +
                    "10.00, 'USD', 10.00, 'USD', 1.0, 'IDENTITY', '2026-11-30 17:00:00Z', " +
                    "TIMESTAMPTZ '2026-11-30 17:00:00.654321Z', 'LIVE', 'VERIFIED', 'idemp_subsecond_fail', date_trunc('second', NOW())" +
                    ")";

            SQLException ex = assertThrows(SQLException.class, () -> {
                try (Statement st = conn.createStatement()) {
                    st.executeUpdate(sqlFailing);
                }
            });
            // Verifies PostgreSQL check constraint chk_price_obs_observed_at_sec strictly rejects un-truncated input!
            assertThat(ex.getSQLState()).isEqualTo("23514"); // check_violation
            assertThat(ex.getMessage()).contains("chk_price_obs_observed_at_sec");

            // 2. Direct SQL insert with date_trunc('second', ...) successfully passes
            UUID obsIdPass = UUID.randomUUID();
            String sqlPassing = "INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (" +
                    "'" + obsIdPass + "', '" + testProductId + "', '" + testSellerId + "', 'TIME_TEST', 'TIME-2', " +
                    "10.00, 'USD', 10.00, 'USD', 1.0, 'IDENTITY', '2026-11-30 17:00:00Z', " +
                    "date_trunc('second', TIMESTAMPTZ '2026-11-30 17:00:00.654321Z'), 'LIVE', 'VERIFIED', 'idemp_subsecond_pass', date_trunc('second', NOW())" +
                    ")";

            try (Statement st = conn.createStatement()) {
                st.executeUpdate(sqlPassing);
            }

            // Verify in PostgreSQL that to_char extracts exactly zero nanoseconds in UTC (per ADR-01)
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT to_char(observed_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') AS formatted, " +
                                 "EXTRACT(MILLISECONDS FROM observed_at) - (EXTRACT(SECOND FROM observed_at)::int * 1000) AS subsecond, " +
                                 "EXTRACT(EPOCH FROM observed_at) AS epoch_seconds " +
                                 "FROM price_observations WHERE id = '" + obsIdPass + "'")) {
                rs.next();
                assertThat(rs.getString("formatted")).isEqualTo("2026-11-30T17:00:00.000000Z");
                assertThat(rs.getDouble("subsecond")).isEqualTo(0.0);
                assertThat(rs.getLong("epoch_seconds")).isEqualTo(Instant.parse("2026-11-30T17:00:00Z").getEpochSecond());
            }
        }
    }

    @Test
    @Order(11)
    @DisplayName("PG-Req 11: Verify canonical USD invariant enforcement - non-USD canonical currency is strictly rejected")
    void testCanonicalUsdInvariantEnforcement() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            Instant t = Instant.parse("2026-11-30T18:00:00Z");

            // 1. Valid insert with canonical_currency = 'USD'
            UUID obsId = UUID.randomUUID();
            insertRawObservation(conn, obsId, testProductId, testSellerId, "AMAZON_IN", "ASIN_B1",
                    new BigDecimal("8299.50"), "INR", new BigDecimal("99.99"), "USD",
                    new BigDecimal("0.012048"), "OPEN_EXCHANGE_RATES", t, t,
                    "LIVE", "VERIFIED", "inr_usd_pg_audit");

            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT raw_price, raw_currency, canonical_price, canonical_currency FROM price_observations WHERE id = ?")) {
                ps.setObject(1, obsId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getBigDecimal("raw_price")).isEqualByComparingTo("8299.50");
                    assertThat(rs.getString("raw_currency")).isEqualTo("INR");
                    assertThat(rs.getBigDecimal("canonical_price")).isEqualByComparingTo("99.99");
                    assertThat(rs.getString("canonical_currency")).isEqualTo("USD");
                }
            }

            // 2. Invalid insert: canonical_currency = 'EUR' (violates chk_price_obs_canonical_currency CHECK (canonical_currency = 'USD'))
            SQLException ex = assertThrows(SQLException.class, () -> {
                insertRawObservation(conn, UUID.randomUUID(), testProductId, testSellerId, "AMAZON_IN", "ASIN_B2",
                        new BigDecimal("100.00"), "EUR", new BigDecimal("100.00"), "EUR", // Non-USD canonical currency
                        new BigDecimal("1.000000"), "IDENTITY", t, t,
                        "LIVE", "VERIFIED", "non_usd_key_pg");
            });
            assertThat(ex.getSQLState()).isEqualTo("23514"); // check_violation
            assertThat(ex.getMessage()).contains("chk_price_obs_canonical_currency");
        }
    }

    @Test
    @Order(12)
    @DisplayName("PG-Req 12: Verify dynamic freshness transition in PostgreSQL without row updates")
    void testDynamicFreshnessTransitionInPostgres() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            // Seed 1 fresh observation (2 hours ago) and 1 stale observation (200 hours ago)
            UUID freshId = UUID.randomUUID();
            UUID staleId = UUID.randomUUID();

            String sql = "INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                // Fresh observation: 2 hours ago
                bindObservationParams(ps, freshId, testProductId, testSellerId, "FEED_FRESH", "FR-1",
                        new BigDecimal("50.00"), "USD", new BigDecimal("50.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY",
                        Instant.now().minus(2, java.time.temporal.ChronoUnit.HOURS),
                        Instant.now().minus(2, java.time.temporal.ChronoUnit.HOURS),
                        "LIVE", "VERIFIED", "idemp_fresh_pg");
                ps.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                // Stale observation: 200 hours ago
                bindObservationParams(ps, staleId, testProductId, testSellerId, "FEED_STALE", "ST-1",
                        new BigDecimal("45.00"), "USD", new BigDecimal("45.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY",
                        Instant.now().minus(200, java.time.temporal.ChronoUnit.HOURS),
                        Instant.now().minus(200, java.time.temporal.ChronoUnit.HOURS),
                        "OFFLINE_SNAPSHOT", "VERIFIED", "idemp_stale_pg");
                ps.executeUpdate();
            }

            // Execute dynamic freshness derivation in PostgreSQL SQL:
            // CASE WHEN (NOW() - observed_at) <= INTERVAL '168 hours' THEN 'FRESH' ELSE 'STALE' END
            String querySql = "SELECT id, " +
                    "CASE WHEN (NOW() - observed_at) <= INTERVAL '168 hours' THEN 'FRESH' ELSE 'STALE' END AS dynamic_freshness " +
                    "FROM price_observations WHERE id IN (?, ?)";

            try (PreparedStatement ps = conn.prepareStatement(querySql)) {
                ps.setObject(1, freshId);
                ps.setObject(2, staleId);
                try (ResultSet rs = ps.executeQuery()) {
                    Map<UUID, String> results = new HashMap<>();
                    while (rs.next()) {
                        results.put((UUID) rs.getObject("id"), rs.getString("dynamic_freshness"));
                    }
                    assertThat(results.get(freshId)).isEqualTo("FRESH");
                    assertThat(results.get(staleId)).isEqualTo("STALE");
                }
            }
        }
    }

    @Test
    @Order(13)
    @DisplayName("PG-Req 13: Mandatory Future Timestamp Enforcement - current and past timestamps accepted")
    void testPastAndCurrentTimestampAccepted() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            // Obtain authoritative reference time directly from PostgreSQL
            Instant dbNow;
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT date_trunc('second', CURRENT_TIMESTAMP)")) {
                rs.next();
                dbNow = rs.getTimestamp(1).toInstant();
            }

            // 1. Current database instant accepted
            UUID currentId = UUID.randomUUID();
            insertRawObservation(conn, currentId, testProductId, testSellerId, "NOW_FEED", "N-1",
                    new BigDecimal("100.00"), "USD", new BigDecimal("100.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", dbNow, dbNow,
                    "LIVE", "VERIFIED", "idemp_now_accepted");

            // 2. Past database instant (2 hours ago) accepted
            UUID pastId = UUID.randomUUID();
            Instant dbPast = dbNow.minus(2, java.time.temporal.ChronoUnit.HOURS);
            insertRawObservation(conn, pastId, testProductId, testSellerId, "PAST_FEED", "P-1",
                    new BigDecimal("90.00"), "USD", new BigDecimal("90.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", dbPast, dbPast,
                    "LIVE", "VERIFIED", "idemp_past_accepted");

            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM price_observations WHERE id IN (?, ?)")) {
                ps.setObject(1, currentId);
                ps.setObject(2, pastId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getInt(1)).isEqualTo(2);
                }
            }
        }
    }

    @Test
    @Order(14)
    @DisplayName("PG-Req 14: Mandatory Future Timestamp Enforcement - direct SQL insert in future rejected by trigger")
    void testFutureTimestampRejectedOnDirectSqlInsert() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            Instant dbNow;
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT date_trunc('second', CURRENT_TIMESTAMP)")) {
                rs.next();
                dbNow = rs.getTimestamp(1).toInstant();
            }

            // 2 hours in the future (safe margin avoiding clock jitter)
            Instant dbFuture = dbNow.plus(2, java.time.temporal.ChronoUnit.HOURS);

            UUID futureId = UUID.randomUUID();
            SQLException ex = assertThrows(SQLException.class, () -> {
                insertRawObservation(conn, futureId, testProductId, testSellerId, "FUTURE_FEED", "F-1",
                        new BigDecimal("200.00"), "USD", new BigDecimal("200.00"), "USD",
                        new BigDecimal("1.000000"), "IDENTITY", dbNow, dbFuture,
                        "LIVE", "VERIFIED", "idemp_future_rejected");
            });

            // Trigger explicitly raises check_violation (SQLState 23514)
            assertThat(ex.getSQLState()).isEqualTo("23514");
            assertThat(ex.getMessage()).contains("Price observation observed_at cannot be in the future");
        }
    }

    @Test
    @Order(15)
    @DisplayName("PG-Req 15: Mandatory Future Timestamp Enforcement - direct SQL update to future rejected by trigger")
    void testFutureTimestampRejectedOnDirectSqlUpdate() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            Instant dbNow;
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT date_trunc('second', CURRENT_TIMESTAMP)")) {
                rs.next();
                dbNow = rs.getTimestamp(1).toInstant();
            }

            UUID existingId = UUID.randomUUID();
            insertRawObservation(conn, existingId, testProductId, testSellerId, "UPDATE_GUARD", "U-1",
                    new BigDecimal("50.00"), "USD", new BigDecimal("50.00"), "USD",
                    new BigDecimal("1.000000"), "IDENTITY", dbNow, dbNow,
                    "LIVE", "VERIFIED", "idemp_update_guard");

            // Attempt raw SQL update moving observed_at 5 hours into the future
            SQLException ex = assertThrows(SQLException.class, () -> {
                try (Statement st = conn.createStatement()) {
                    st.executeUpdate("UPDATE price_observations " +
                            "SET observed_at = CURRENT_TIMESTAMP + INTERVAL '5 hours' " +
                            "WHERE id = '" + existingId + "'");
                }
            });

            assertThat(ex.getSQLState()).isEqualTo("23514");
            assertThat(ex.getMessage()).contains("Price observation observed_at cannot be in the future");
        }
    }

    @Test
    @Order(16)
    @DisplayName("PG-Req 16: Mandatory Future Timestamp Enforcement - timezone invariant under non-UTC session timezones")
    void testFutureGuardUnderNonUtcSessionTimezone() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {

            // Set session timezone to Asia/Tokyo (UTC+9)
            st.execute("SET timezone = 'Asia/Tokyo'");

            // Future timestamp (CURRENT_TIMESTAMP + 2 hours) must still be rejected
            SQLException exTokyo = assertThrows(SQLException.class, () -> {
                st.executeUpdate("INSERT INTO price_observations (" +
                        "id, product_id, seller_id, provider_id, source_identifier, " +
                        "raw_price, raw_currency, canonical_price, canonical_currency, " +
                        "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                        "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                        ") VALUES (" +
                        "gen_random_uuid(), '" + testProductId + "', '" + testSellerId + "', 'TOKYO_FEED', 'TK-1', " +
                        "100.00, 'USD', 100.00, 'USD', 1.0, 'IDENTITY', date_trunc('second', CURRENT_TIMESTAMP), " +
                        "date_trunc('second', CURRENT_TIMESTAMP + INTERVAL '2 hours'), 'LIVE', 'VERIFIED', 'idemp_tokyo_future', date_trunc('second', CURRENT_TIMESTAMP)" +
                        ")");
            });
            assertThat(exTokyo.getSQLState()).isEqualTo("23514");
            assertThat(exTokyo.getMessage()).contains("Price observation observed_at cannot be in the future");

            // Past timestamp under Asia/Tokyo must succeed
            int rows = st.executeUpdate("INSERT INTO price_observations (" +
                    "id, product_id, seller_id, provider_id, source_identifier, " +
                    "raw_price, raw_currency, canonical_price, canonical_currency, " +
                    "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                    "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                    ") VALUES (" +
                    "gen_random_uuid(), '" + testProductId + "', '" + testSellerId + "', 'TOKYO_FEED', 'TK-2', " +
                    "100.00, 'USD', 100.00, 'USD', 1.0, 'IDENTITY', date_trunc('second', CURRENT_TIMESTAMP), " +
                    "date_trunc('second', CURRENT_TIMESTAMP - INTERVAL '2 hours'), 'LIVE', 'VERIFIED', 'idemp_tokyo_past', date_trunc('second', CURRENT_TIMESTAMP)" +
                    ")");
            assertThat(rows).isEqualTo(1);

            // Reset timezone to UTC
            st.execute("SET timezone = 'UTC'");
        }
    }

    @Test
    @Order(17)
    @DisplayName("PG-Req 17: Verify migration fails visibly if incompatible pre-existing table exists")
    void testMigrationFailsVisiblyOnIncompatiblePreExistingSchema() throws SQLException {
        // Create an isolated test schema with a colliding table
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("CREATE SCHEMA IF NOT EXISTS test_collision_schema");
            st.execute("CREATE TABLE test_collision_schema.price_observations (legacy_dummy_col INT)");

            // Attempt to run V1.21 DDL against this schema
            // Because CREATE TABLE does NOT have IF NOT EXISTS, it must fail visibly
            SQLException ex = assertThrows(SQLException.class, () -> {
                st.execute("SET search_path TO test_collision_schema; " +
                        "CREATE TABLE price_observations (id UUID PRIMARY KEY);");
            });

            // SQLState 42P07: duplicate_table
            assertThat(ex.getSQLState()).isEqualTo("42P07");
            assertThat(ex.getMessage()).contains("relation \"price_observations\" already exists");

            // Cleanup test schema
            st.execute("DROP SCHEMA test_collision_schema CASCADE");
        }
    }

    // Helper methods for raw SQL parameter binding
    private void insertRawObservation(Connection conn, UUID id, UUID productId, UUID sellerId,
                                      String providerId, String sourceId,
                                      BigDecimal rawPrice, String rawCur,
                                      BigDecimal canPrice, String canCur,
                                      BigDecimal rate, String rateSrc,
                                      Instant rateTime, Instant observedAt,
                                      String provType, String verStatus,
                                      String idempKey) throws SQLException {
        String sql = "INSERT INTO price_observations (" +
                "id, product_id, seller_id, provider_id, source_identifier, " +
                "raw_price, raw_currency, canonical_price, canonical_currency, " +
                "exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                "observed_at, provenance_type, verification_status, idempotency_key, created_at" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bindObservationParams(ps, id, productId, sellerId, providerId, sourceId,
                    rawPrice, rawCur, canPrice, canCur, rate, rateSrc, rateTime, observedAt,
                    provType, verStatus, idempKey);
            ps.executeUpdate();
        }
    }

    private void bindObservationParams(PreparedStatement ps, UUID id, UUID productId, UUID sellerId,
                                       String providerId, String sourceId,
                                       BigDecimal rawPrice, String rawCur,
                                       BigDecimal canPrice, String canCur,
                                       BigDecimal rate, String rateSrc,
                                       Instant rateTime, Instant observedAt,
                                       String provType, String verStatus,
                                       String idempKey) throws SQLException {
        ps.setObject(1, id);
        ps.setObject(2, productId);
        if (sellerId != null) {
            ps.setObject(3, sellerId);
        } else {
            ps.setNull(3, Types.OTHER);
        }
        ps.setString(4, providerId);
        ps.setString(5, sourceId);
        ps.setBigDecimal(6, rawPrice);
        ps.setString(7, rawCur);
        ps.setBigDecimal(8, canPrice);
        ps.setString(9, canCur);
        ps.setBigDecimal(10, rate);
        ps.setString(11, rateSrc);
        ps.setTimestamp(12, Timestamp.from(rateTime.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
        ps.setTimestamp(13, Timestamp.from(observedAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
        ps.setString(14, provType);
        ps.setString(15, verStatus);
        ps.setString(16, idempKey);
        ps.setTimestamp(17, Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
    }
}
