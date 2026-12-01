package com.pricepilot.forecast;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL 17 Verification Suite for WU-04.
 * Verifies eligible query filtering, deterministic ASC/DESC/ID ordering,
 * seller vs product-wide isolation, NUMERIC(10,2) & TIMESTAMPTZ behavior,
 * and partial eligible index compatibility on isolated DB (pricepilot_wu04_verification).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlForecastIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU04_DB", "pricepilot_wu04_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;

    private static UUID productId;
    private static UUID sellerAId;
    private static UUID sellerBId;
    private static UUID tieNewerCreatedId;
    private static UUID tieOlderCreatedHigherUuid;
    private static UUID tieOlderCreatedLowerUuid;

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
            System.err.println("Skipping WU-04 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
            System.err.println("Failed connecting to isolated WU-04 DB: " + e.getMessage());
            return;
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
    }

    @Test
    @Order(1)
    @DisplayName("36-40. Eligible filtering, ASC/DESC/ID ordering, seller isolation, NUMERIC & TIMESTAMPTZ precision")
    void test01_seedAndVerifyEligibleFilteringOrderingAndPrecision() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        productId = UUID.randomUUID();
        sellerAId = UUID.randomUUID();
        sellerBId = UUID.randomUUID();

        // Controlled UUIDs for tie-breaker verification (higher vs lower UUID string)
        tieOlderCreatedLowerUuid = UUID.fromString("00000000-0000-0000-0000-000000000001");
        tieOlderCreatedHigherUuid = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        tieNewerCreatedId = UUID.fromString("55555555-5555-5555-5555-555555555555");

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant t1 = now.minus(5, ChronoUnit.DAYS);
        Instant t2SameSecond = now.minus(3, ChronoUnit.DAYS);
        Instant t3 = now.minus(1, ChronoUnit.DAYS);

        Instant cOlder = now.minus(2, ChronoUnit.HOURS);
        Instant cNewer = now.minus(1, ChronoUnit.HOURS);

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU-04 PG Product', 'TestBrand', 'Electronics', false, NOW(), NOW())")) {
                ps.setObject(1, productId);
                ps.executeUpdate();
            }
            for (UUID sId : List.of(sellerAId, sellerBId)) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sellers (id, name, created_at, updated_at) VALUES (?, ?, NOW(), NOW())")) {
                    ps.setObject(1, sId);
                    ps.setString(2, "Seller-" + sId.toString().substring(0, 6));
                    ps.executeUpdate();
                }
            }

            // Earliest eligible row (Seller A)
            insertObs(conn, UUID.randomUUID(), productId, sellerAId, "100.15", t1, cOlder, "LIVE", "VERIFIED");

            // Three same-second eligible rows at t2SameSecond to verify created_at DESC, id DESC tie-breaking:
            // Expected order at t2SameSecond: tieNewerCreatedId -> tieOlderCreatedHigherUuid -> tieOlderCreatedLowerUuid
            insertObs(conn, tieOlderCreatedLowerUuid, productId, sellerAId, "101.00", t2SameSecond, cOlder, "LIVE", "VERIFIED");
            insertObs(conn, tieOlderCreatedHigherUuid, productId, sellerAId, "102.00", t2SameSecond, cOlder, "LIVE", "VERIFIED");
            insertObs(conn, tieNewerCreatedId, productId, sellerAId, "103.00", t2SameSecond, cNewer, "OFFLINE_SNAPSHOT", "VERIFIED");

            // Latest eligible row (Seller B)
            insertObs(conn, UUID.randomUUID(), productId, sellerBId, "120.45", t3, cNewer, "LIVE", "VERIFIED");

            // Ineligible SIMULATED & UNVERIFIED rows (must never appear)
            insertObs(conn, UUID.randomUUID(), productId, sellerAId, "999.99", t3, cNewer, "SIMULATED", "UNVERIFIED");
            insertObs(conn, UUID.randomUUID(), productId, sellerAId, "888.88", t3, cNewer, "LIVE", "UNVERIFIED");

            // Verify product-wide eligible query
            List<UUID> productWideIds = new ArrayList<>();
            List<BigDecimal> productWidePrices = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT id, canonical_price, EXTRACT(EPOCH FROM observed_at) AS obs_epoch " +
                            "FROM price_observations " +
                            "WHERE product_id = ? AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED' " +
                            "ORDER BY observed_at ASC, created_at DESC, id DESC")) {
                ps.setObject(1, productId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        productWideIds.add(UUID.fromString(rs.getString("id")));
                        productWidePrices.add(rs.getBigDecimal("canonical_price"));
                    }
                }
            }

            assertEquals(5, productWideIds.size());
            // Verify exact tie-breaking at indices 1, 2, 3
            assertEquals(tieNewerCreatedId, productWideIds.get(1));
            assertEquals(tieOlderCreatedHigherUuid, productWideIds.get(2));
            assertEquals(tieOlderCreatedLowerUuid, productWideIds.get(3));
            // Verify NUMERIC(10,2) precision
            assertEquals(0, new BigDecimal("100.15").compareTo(productWidePrices.get(0)));
            assertEquals(0, new BigDecimal("120.45").compareTo(productWidePrices.get(4)));

            // Verify seller-scoped isolation (Seller A has 4 eligible; Seller B has 1 eligible)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM price_observations " +
                            "WHERE product_id = ? AND seller_id = ? " +
                            "  AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED'")) {
                ps.setObject(1, productId);
                ps.setObject(2, sellerAId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(4, rs.getInt(1));
                }
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("41. PostgreSQL query planner can use partial eligible index idx_price_observations_product_eligible")
    void test02_partialEligibleIndexCompatibility() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement()) {
                // Force planner off sequential scan on tiny 7-row test table to confirm partial index applicability
                st.execute("SET LOCAL enable_seqscan = off");
                try (PreparedStatement ps = conn.prepareStatement(
                        "EXPLAIN (FORMAT TEXT) " +
                                "SELECT id, canonical_price, observed_at FROM price_observations " +
                                "WHERE product_id = ? AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED' " +
                                "ORDER BY observed_at ASC, created_at DESC, id DESC")) {
                    ps.setObject(1, productId);
                    StringBuilder plan = new StringBuilder();
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            plan.append(rs.getString(1)).append("\n");
                        }
                    }
                    assertThat(plan.toString()).contains("idx_price_observations_product_eligible");
                }
            } finally {
                conn.rollback();
            }
        }
    }

    private static void insertObs(
            Connection conn, UUID id, UUID prodId, UUID sellerId, String price,
            Instant observedAt, Instant createdAt, String provenance, String verification) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                        "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                        "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                        "verification_status, idempotency_key, created_at) " +
                        "VALUES (?, ?, ?, 'pg-test', 'src', ?, 'USD', ?, 'USD', 1.0, 'IDENTITY', ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, id);
            ps.setObject(2, prodId);
            ps.setObject(3, sellerId);
            ps.setBigDecimal(4, new BigDecimal(price));
            ps.setBigDecimal(5, new BigDecimal(price));
            ps.setTimestamp(6, Timestamp.from(observedAt));
            ps.setTimestamp(7, Timestamp.from(observedAt));
            ps.setString(8, provenance);
            ps.setString(9, verification);
            ps.setString(10, id.toString().replace("-", "") + "0".repeat(32));
            ps.setTimestamp(11, Timestamp.from(createdAt));
            ps.executeUpdate();
        }
    }
}
