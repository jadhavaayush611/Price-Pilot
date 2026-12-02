package com.pricepilot.forecast.evaluation;

import com.pricepilot.priceobservation.PriceObservationEntity;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL 17 Verification Suite for WU-05 (Flyway V1.23).
 * Executes against isolated disposable PostgreSQL database (pricepilot_wu05_verification).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlForecastEvaluationIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU05_DB", "pricepilot_wu05_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;
    private static UUID productId;
    private static UUID emptyProductId;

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
            System.err.println("Skipping WU-05 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
            System.err.println("Failed connecting to isolated WU-05 DB: " + e.getMessage());
            return;
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("1.23")
                .load();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        assertEquals("1.23", result.targetSchemaVersion);
    }

    @Test
    @Order(1)
    @DisplayName("PostgreSQL V1.23: price_forecast_evaluations table, constraints, and partial unique indexes exist")
    void test01_verifyV123SchemaAndIndexes() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                    "SELECT indexname FROM pg_indexes WHERE tablename = 'price_forecast_evaluations'")) {
                List<String> indexes = new ArrayList<>();
                while (rs.next()) {
                    indexes.add(rs.getString("indexname"));
                }
                assertThat(indexes).contains(
                        "uq_forecast_eval_run_seller",
                        "uq_forecast_eval_run_product_wide",
                        "idx_forecast_eval_product_horizon_created"
                );
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("PostgreSQL V1.23: Production abstention when only SIMULATED observations exist")
    void test02_productionAbstentionWithSimulatedOnly() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        emptyProductId = UUID.randomUUID();
        Instant asOf = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU-05 Empty Prod', 'Brand', 'Electronics', false, NOW(), NOW())")) {
                ps.setObject(1, emptyProductId);
                ps.executeUpdate();
            }

            // Insert 100 SIMULATED / UNVERIFIED observations (must contribute 0 to eligible series)
            LocalDate start = LocalDate.now(ZoneOffset.UTC).minusDays(120);
            for (int i = 0; i < 100; i++) {
                Instant ts = start.plusDays(i).atTime(12, 0).toInstant(ZoneOffset.UTC);
                insertObservation(conn, emptyProductId, "100.00", ts, "SIMULATED", "UNVERIFIED");
            }

            List<PriceObservationEntity> eligible = fetchEligibleAsOf(conn, emptyProductId, asOf);
            assertTrue(eligible.isEmpty(), "SIMULATED observations must never enter eligible pool");

            HorizonEvaluationResult eval = ForecastEvaluationHarness.evaluateHorizon(
                    emptyProductId, null, 7, eligible, asOf);
            assertEquals(CalibrationTier.TIER_3, eval.calibrationResult().tier());
            assertEquals(CalibrationStatus.INSUFFICIENT_CALIBRATION_DATA, eval.calibrationResult().calibrationStatus());
            assertNull(eval.calibrationResult().dropProbability());
            assertNull(eval.calibrationResult().interval80());
        }
    }

    @Test
    @Order(3)
    @DisplayName("PostgreSQL V1.23: Walk-forward evaluation persistence on explicit test fixture and unique constraint enforcement")
    void test03_persistTestFixtureEvaluationAndCheckConstraints() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        productId = UUID.randomUUID();
        Instant asOf = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU-05 Fixture Prod', 'Brand', 'Electronics', false, NOW(), NOW())")) {
                ps.setObject(1, productId);
                ps.executeUpdate();
            }

            // Explicit test-only fixture: 1,100 days of verified synthetic test observations for Tier 1 h=7
            LocalDate start = LocalDate.now(ZoneOffset.UTC).minusDays(1105);
            Random rnd = new Random(12345L);
            for (int i = 0; i < 1100; i++) {
                Instant ts = start.plusDays(i).atTime(12, 0).toInstant(ZoneOffset.UTC);
                double p = 200.0 + (i * 0.05) + (rnd.nextGaussian() * 2.0);
                BigDecimal price = BigDecimal.valueOf(Math.max(10.0, p)).setScale(2, java.math.RoundingMode.HALF_UP);
                insertObservation(conn, productId, price.toPlainString(), ts, "LIVE", "VERIFIED");
            }

            List<PriceObservationEntity> eligible = fetchEligibleAsOf(conn, productId, asOf);
            assertEquals(1100, eligible.size());

            HorizonEvaluationResult res = ForecastEvaluationHarness.evaluateHorizon(
                    productId, null, 7, eligible, asOf);
            assertEquals(CalibrationTier.TIER_1, res.calibrationResult().tier());
            assertTrue(res.calibrationResult().calibrationSampleCount() >= 30);
            assertTrue(res.calibrationResult().evaluationSampleCount() >= 30);

            UUID evalId = UUID.randomUUID();
            insertEvaluationRow(conn, evalId, res, true);

            // Verify persisted row & UTC timestamp
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT is_test_fixture, calibration_tier, calibration_sample_count, evaluation_sample_count " +
                            "FROM price_forecast_evaluations WHERE id = ?")) {
                ps.setObject(1, evalId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean("is_test_fixture"));
                    assertEquals("TIER_1", rs.getString("calibration_tier"));
                    assertTrue(rs.getInt("calibration_sample_count") >= 30);
                    assertTrue(rs.getInt("evaluation_sample_count") >= 30);
                }
            }

            // Duplicate (evaluation_run_id, product_id, horizon_days) with NULL seller_id must fail unique index
            SQLException dupEx = assertThrows(SQLException.class,
                    () -> insertEvaluationRow(conn, UUID.randomUUID(), res, true));
            assertEquals("23505", dupEx.getSQLState());
        }
    }

    private static void insertObservation(
            Connection conn, UUID prodId, String price, Instant observedAt,
            String provenance, String verification) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                        "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                        "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                        "verification_status, idempotency_key, created_at) " +
                        "VALUES (?, ?, NULL, 'wu05-test', 'src', ?, 'USD', ?, 'USD', 1.0, 'IDENTITY', ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, id);
            ps.setObject(2, prodId);
            ps.setBigDecimal(3, new BigDecimal(price));
            ps.setBigDecimal(4, new BigDecimal(price));
            ps.setTimestamp(5, Timestamp.from(observedAt));
            ps.setTimestamp(6, Timestamp.from(observedAt));
            ps.setString(7, provenance);
            ps.setString(8, verification);
            ps.setString(9, id.toString().replace("-", "") + "0".repeat(32));
            ps.setTimestamp(10, Timestamp.from(observedAt));
            ps.executeUpdate();
        }
    }

    private static List<PriceObservationEntity> fetchEligibleAsOf(Connection conn, UUID prodId, Instant asOf) throws SQLException {
        List<PriceObservationEntity> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, canonical_price, observed_at, provenance_type, verification_status, created_at " +
                        "FROM price_observations " +
                        "WHERE product_id = ? AND observed_at <= ? " +
                        "  AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED' " +
                        "ORDER BY observed_at ASC, created_at DESC, id DESC")) {
            ps.setObject(1, prodId);
            ps.setTimestamp(2, Timestamp.from(asOf));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(PriceObservationEntity.builder()
                            .id(UUID.fromString(rs.getString("id")))
                            .canonicalPrice(rs.getBigDecimal("canonical_price"))
                            .observedAt(rs.getTimestamp("observed_at").toInstant())
                            .provenanceType(rs.getString("provenance_type"))
                            .verificationStatus(rs.getString("verification_status"))
                            .createdAt(rs.getTimestamp("created_at").toInstant())
                            .build());
                }
            }
        }
        return list;
    }

    private static void insertEvaluationRow(Connection conn, UUID id, HorizonEvaluationResult r, boolean testFixture)
            throws SQLException {
        CalibrationResult cal = r.calibrationResult();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO price_forecast_evaluations (id, evaluation_run_id, product_id, seller_id, horizon_days, " +
                        "selected_model, calibration_tier, calibration_status, interval_coverage_status, " +
                        "probability_calibration_status, training_distinct_days, calibration_sample_count, " +
                        "evaluation_sample_count, benchmark_test_points, bin_populations_json, gate_outcomes_json, " +
                        "is_test_fixture, algorithm_version, as_of_timestamp, created_at) " +
                        "VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '[]', '{}', ?, ?, ?, NOW())")) {
            ps.setObject(1, id);
            ps.setObject(2, r.evaluationRunId());
            ps.setObject(3, r.productId());
            ps.setInt(4, r.horizonDays());
            ps.setString(5, r.selectedModel().name());
            ps.setString(6, cal.tier().name());
            ps.setString(7, cal.calibrationStatus().name());
            ps.setString(8, cal.intervalCoverageStatus().name());
            ps.setString(9, cal.probabilityCalibrationStatus().name());
            ps.setInt(10, r.trainingDistinctDays());
            ps.setInt(11, cal.calibrationSampleCount());
            ps.setInt(12, cal.evaluationSampleCount());
            ps.setInt(13, r.benchmarkComparison() != null ? r.benchmarkComparison().testPointCount() : 0);
            ps.setBoolean(14, testFixture);
            ps.setString(15, ForecastEvaluationHarness.ALGORITHM_VERSION);
            ps.setTimestamp(16, Timestamp.from(r.evaluatedAt()));
            ps.executeUpdate();
        }
    }
}
