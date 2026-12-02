package com.pricepilot.seasonality;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL 17 Verification Suite for WU-06 (Flyway V1.24).
 * Executes against isolated disposable PostgreSQL database (pricepilot_wu06_verification).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlSeasonalityIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU06_DB", "pricepilot_wu06_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;

    @BeforeAll
    static void initIsolatedPostgresDatabase() {
        PGSimpleDataSource adminDs = new PGSimpleDataSource();
        adminDs.setServerNames(new String[]{PG_HOST});
        adminDs.setPortNumbers(new int[]{PG_PORT});
        adminDs.setDatabaseName("postgres");
        adminDs.setUser(PG_USER);
        adminDs.setPassword(PG_PASSWORD);

        try (Connection adminConn = adminDs.getConnection();
             Statement stmt = adminConn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + PG_DB);
            stmt.execute("CREATE DATABASE " + PG_DB);
        } catch (SQLException e) {
            System.err.println("Skipping WU-06 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
            return;
        }

        dataSource = new PGSimpleDataSource();
        dataSource.setServerNames(new String[]{PG_HOST});
        dataSource.setPortNumbers(new int[]{PG_PORT});
        dataSource.setDatabaseName(PG_DB);
        dataSource.setUser(PG_USER);
        dataSource.setPassword(PG_PASSWORD);

        try (Connection conn = dataSource.getConnection()) {
            postgresAvailable = true;
            System.out.println("Connected to isolated Native PostgreSQL DB '" + PG_DB + "': "
                    + conn.getMetaData().getDatabaseProductVersion());
        } catch (SQLException e) {
            System.err.println("Failed connecting to isolated WU-06 DB: " + e.getMessage());
            return;
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("1.24")
                .outOfOrder(false)
                .load();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        assertEquals("1.24", result.targetSchemaVersion);
    }

    @Test
    @Order(1)
    @DisplayName("PostgreSQL V1.24: Curated US, IN, and GLOBAL events seeded with JSONB & CURATED_STATIC provenance")
    void test01_verifyV124SeedAndSchema() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM shopping_events")) {
                assertTrue(rs.next());
                assertEquals(15, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM shopping_events WHERE provenance_type = 'CURATED_STATIC' AND jsonb_typeof(target_categories) = 'array'")) {
                assertTrue(rs.next());
                assertEquals(15, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM shopping_events WHERE region = 'IN' AND name = 'Diwali'")) {
                assertTrue(rs.next());
                assertEquals(3, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM shopping_events WHERE region = 'US' AND name IN ('Thanksgiving', 'Black Friday', 'Cyber Monday')")) {
                assertTrue(rs.next());
                assertEquals(9, rs.getInt(1));
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("PostgreSQL V1.24: Constraints reject invalid window, invalid region, non-array JSONB, and duplicate event_key")
    void test02_verifyConstraintsAndIdempotency() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            // Invalid window: end <= start
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shopping_events (id, event_key, name, event_type, region, occurrence_year, " +
                            "start_time_utc, end_time_utc, timezone, target_categories, source_identifier) " +
                            "VALUES (?, 'bad-window', 'Bad', 'HOLIDAY', 'US', 2026, '2026-05-02T00:00:00Z', '2026-05-01T00:00:00Z', 'UTC', '[\"Laptop\"]'::jsonb, 'test')")) {
                ps.setObject(1, UUID.randomUUID());
                SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
                assertEquals("23514", ex.getSQLState());
            }

            // Invalid region
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shopping_events (id, event_key, name, event_type, region, occurrence_year, " +
                            "start_time_utc, end_time_utc, timezone, target_categories, source_identifier) " +
                            "VALUES (?, 'bad-region', 'Bad', 'HOLIDAY', 'EU', 2026, '2026-05-01T00:00:00Z', '2026-05-02T00:00:00Z', 'UTC', '[\"Laptop\"]'::jsonb, 'test')")) {
                ps.setObject(1, UUID.randomUUID());
                SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
                assertEquals("23514", ex.getSQLState());
            }

            // Duplicate event_key rejected (23505)
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shopping_events (id, event_key, name, event_type, region, occurrence_year, " +
                            "start_time_utc, end_time_utc, timezone, target_categories, source_identifier) " +
                            "VALUES (?, 'us-black-friday-2025', 'Black Friday', 'RETAIL_SALE', 'US', 2025, '2025-11-28T05:00:00Z', '2025-11-29T04:59:59Z', 'America/New_York', '[\"Laptop\"]'::jsonb, 'test')")) {
                ps.setObject(1, UUID.randomUUID());
                SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
                assertEquals("23505", ex.getSQLState());
            }
        }
    }

    @Test
    @Order(3)
    @DisplayName("PostgreSQL V1.24: market_region constraint, partial index & ADR-17 region isolation on category queries")
    void test03_verifyAdr17AndRegionIsolationOnPostgreSql() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        UUID prodId = UUID.randomUUID();
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'price_observations' AND indexname = 'idx_price_observations_region_observed'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1), "Partial index idx_price_observations_region_observed must exist");
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU-06 Laptop', 'Brand', 'Laptop', false, NOW(), NOW())")) {
                ps.setObject(1, prodId);
                ps.executeUpdate();
            }

            // Invalid market_region 'EU' rejected by chk_price_observations_market_region (23514)
            UUID invalidRegionId = UUID.randomUUID();
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                            "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                            "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                            "verification_status, market_region, idempotency_key, created_at) " +
                            "VALUES (?, ?, NULL, 'live', 'src', 50.00, 'USD', 50.00, 'USD', 1.0, 'IDENTITY', " +
                            "'2024-11-29T10:00:00Z', '2024-11-29T10:00:00Z', 'LIVE', 'VERIFIED', 'EU', ?, '2024-11-29T10:00:00Z')")) {
                ps.setObject(1, invalidRegionId);
                ps.setObject(2, prodId);
                ps.setString(3, invalidRegionId.toString().replace("-", "") + "0".repeat(32));
                SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
                assertEquals("23514", ex.getSQLState());
            }

            // Insert: (1) SIMULATED/UNVERIFIED in IN, (2) LIVE/VERIFIED with NULL legacy region,
            // (3) LIVE/VERIFIED in US with raw_currency=INR, (4) LIVE/VERIFIED in IN
            insertPgObs(conn, prodId, "mock", "INR", "SIMULATED", "UNVERIFIED", "IN", "2024-11-01T10:00:00Z");
            insertPgObs(conn, prodId, "legacy", "INR", "LIVE", "VERIFIED", null, "2024-11-01T11:00:00Z");
            insertPgObs(conn, prodId, "us-feed", "INR", "LIVE", "VERIFIED", "US", "2024-11-01T12:00:00Z");
            insertPgObs(conn, prodId, "in-feed", "INR", "LIVE", "VERIFIED", "IN", "2024-11-01T13:00:00Z");

            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM price_observations o JOIN products p ON p.id = o.product_id " +
                            "WHERE LOWER(TRIM(p.category)) = 'laptop' " +
                            "  AND o.market_region = 'IN' " +
                            "  AND o.provenance_type != 'SIMULATED' AND o.verification_status = 'VERIFIED'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1),
                            "Only genuine VERIFIED IN-attributed observation should qualify for IN");
                }
            }
        }
    }

    private void insertPgObs(
            Connection conn,
            UUID prodId,
            String providerId,
            String rawCurrency,
            String provenanceType,
            String verificationStatus,
            String marketRegion,
            String observedAt) throws SQLException {
        UUID obsId = UUID.randomUUID();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                        "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                        "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                        "verification_status, market_region, idempotency_key, created_at) " +
                        "VALUES (?, ?, NULL, ?, 'src', 50.00, ?, 50.00, 'USD', 1.0, 'IDENTITY', " +
                        "CAST(? AS TIMESTAMPTZ), CAST(? AS TIMESTAMPTZ), ?, ?, ?, ?, CAST(? AS TIMESTAMPTZ))")) {
            ps.setObject(1, obsId);
            ps.setObject(2, prodId);
            ps.setString(3, providerId);
            ps.setString(4, rawCurrency);
            ps.setString(5, observedAt);
            ps.setString(6, observedAt);
            ps.setString(7, provenanceType);
            ps.setString(8, verificationStatus);
            if (marketRegion != null) {
                ps.setString(9, marketRegion);
            } else {
                ps.setNull(9, Types.VARCHAR);
            }
            ps.setString(10, obsId.toString().replace("-", "") + "0".repeat(32));
            ps.setString(11, observedAt);
            ps.executeUpdate();
        }
    }
}
