package com.pricepilot.collection;

import com.pricepilot.currency.ConfiguredCurrencyRateProvider;
import com.pricepilot.currency.CurrencyProperties;
import com.pricepilot.priceobservation.PriceObservationRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL Integration Suite for WU-03.
 * Executes against isolated disposable PostgreSQL database (pricepilot_wu03_verification).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlCollectionIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU03_DB", "pricepilot_wu03_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static final Instant FIXED_NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;
    private static PriceObservationIngestionService ingestionService;
    private static ObservationNormalizationService normalizationService;

    private static UUID productId;
    private static UUID sellerId;
    private static UUID priceHistoryId;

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
            System.err.println("Skipping WU-03 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
            System.err.println("Failed connecting to isolated WU-03 DB: " + e.getMessage());
            return;
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);

        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        ingestionService = new PriceObservationIngestionService(jdbcTemplate);

        CurrencyProperties currencyProperties = new CurrencyProperties();
        normalizationService = new ObservationNormalizationService(
                new ConfiguredCurrencyRateProvider(currencyProperties),
                currencyProperties,
                org.mockito.Mockito.mock(PriceObservationRepository.class),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @Order(1)
    @DisplayName("25, 31-32. Seed fixtures; first insertion succeeds with exact raw/canonical USD and UTC precision")
    void test01_firstInsertionAndExactValues() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        productId = UUID.randomUUID();
        sellerId = UUID.randomUUID();
        priceHistoryId = UUID.randomUUID();

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU-03 Test Product', 'TestBrand', 'Electronics', false, NOW(), NOW())")) {
                ps.setObject(1, productId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sellers (id, name, created_at, updated_at) VALUES (?, 'WU-03 Seller', NOW(), NOW())")) {
                ps.setObject(1, sellerId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO price_histories (id, product_id, seller_id, old_price, new_price, price_difference, change_percentage, changed_at, created_at, updated_at) " +
                            "VALUES (?, ?, ?, 100.00, 95.00, -5.00, -5.00, NOW(), NOW(), NOW())")) {
                ps.setObject(1, priceHistoryId);
                ps.setObject(2, productId);
                ps.setObject(3, sellerId);
                ps.executeUpdate();
            }
        }

        Instant obsTime = FIXED_NOW.minus(1, ChronoUnit.HOURS);
        CollectedPriceObservation raw = new CollectedPriceObservation(
                productId, sellerId, "verified-feed", "src-inr-1",
                new BigDecimal("8000.00"), "INR", obsTime, "LIVE", "VERIFIED"
        );
        NormalizedPriceObservation normalized = normalizationService.normalizeAndValidate(raw, false);
        assertTrue(ingestionService.persistIdempotently(normalized));

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                             "EXTRACT(EPOCH FROM observed_at) AS obs_epoch, provenance_type, verification_status " +
                             "FROM price_observations WHERE idempotency_key = ?")) {
            ps.setString(1, normalized.idempotencyKey());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, new BigDecimal("8000.00").compareTo(rs.getBigDecimal("raw_price")));
                assertEquals("INR", rs.getString("raw_currency"));
                assertEquals(0, new BigDecimal("100.00").compareTo(rs.getBigDecimal("canonical_price")));
                assertEquals("USD", rs.getString("canonical_currency"));
                assertEquals(0, new BigDecimal("80.000000").compareTo(rs.getBigDecimal("exchange_rate")));
                assertEquals(obsTime.getEpochSecond(), rs.getLong("obs_epoch"));
                assertEquals("LIVE", rs.getString("provenance_type"));
                assertEquals("VERIFIED", rs.getString("verification_status"));
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("26-27. Replaying same idempotency key inserts no duplicate and handles conflict safely")
    void test02_replaySameIdempotencyKeyDeduplicatesSafely() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        Instant obsTime = FIXED_NOW.minus(1, ChronoUnit.HOURS);
        CollectedPriceObservation raw = new CollectedPriceObservation(
                productId, sellerId, "verified-feed", "src-inr-1",
                new BigDecimal("8000.00"), "INR", obsTime, "LIVE", "VERIFIED"
        );
        NormalizedPriceObservation replay = normalizationService.normalizeAndValidate(raw, false);
        assertFalse(ingestionService.persistIdempotently(replay), "Duplicate idempotency_key must return false");

        assertEquals(1, countObservationsForProduct(productId));
    }

    @Test
    @Order(3)
    @DisplayName("28. Partial unique-index conflict with non-null seller (distinct idempotency key) is handled safely")
    void test03_partialUniqueIndexConflictWithNonNullSeller() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        Instant obsTime = FIXED_NOW.minus(1, ChronoUnit.HOURS);
        NormalizedPriceObservation conflictingNaturalKey = new NormalizedPriceObservation(
                UUID.randomUUID(), productId, sellerId, "verified-feed", "src-inr-1",
                new BigDecimal("8000.00"), "INR", new BigDecimal("100.00"), "USD",
                new BigDecimal("80.000000"), "CONFIGURED_STATIC_RATES", FIXED_NOW,
                obsTime, "LIVE", "VERIFIED", "f".repeat(64), FIXED_NOW
        );
        assertFalse(ingestionService.persistIdempotently(conflictingNaturalKey),
                "Seller-present partial unique index conflict must return false without throwing");
        assertEquals(1, countObservationsForProduct(productId));
    }

    @Test
    @Order(4)
    @DisplayName("29. Partial unique-index conflict with NULL seller is handled safely")
    void test04_partialUniqueIndexConflictWithNullSeller() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        Instant obsTime = FIXED_NOW.minus(2, ChronoUnit.HOURS);
        CollectedPriceObservation nullSellerRaw = new CollectedPriceObservation(
                productId, null, "verified-feed", "src-null-seller",
                new BigDecimal("125.00"), "USD", obsTime, "OFFLINE_SNAPSHOT", "VERIFIED"
        );
        NormalizedPriceObservation first = normalizationService.normalizeAndValidate(nullSellerRaw, false);
        assertTrue(ingestionService.persistIdempotently(first));

        // Same 5-field null-seller natural key with different idempotency_key
        NormalizedPriceObservation second = new NormalizedPriceObservation(
                UUID.randomUUID(), productId, null, "verified-feed", "src-null-seller",
                new BigDecimal("125.00"), "USD", new BigDecimal("125.00"), "USD",
                new BigDecimal("1.000000"), "IDENTITY", FIXED_NOW,
                obsTime, "OFFLINE_SNAPSHOT", "VERIFIED", "e".repeat(64), FIXED_NOW
        );
        assertFalse(ingestionService.persistIdempotently(second),
                "Null-seller partial unique index conflict must return false without throwing");
    }

    @Test
    @Order(5)
    @DisplayName("30. Distinct price observations within the same second follow WU-01 semantics")
    void test05_distinctPriceSameSecondAllowed() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        Instant sameSecond = FIXED_NOW.minus(2, ChronoUnit.HOURS);
        CollectedPriceObservation distinctPrice = new CollectedPriceObservation(
                productId, null, "verified-feed", "src-null-seller-2",
                new BigDecimal("126.00"), "USD", sameSecond, "OFFLINE_SNAPSHOT", "VERIFIED"
        );
        NormalizedPriceObservation normalized = normalizationService.normalizeAndValidate(distinctPrice, false);
        assertTrue(ingestionService.persistIdempotently(normalized));
    }

    @Test
    @Order(6)
    @DisplayName("33. Future-timestamp database trigger remains effective")
    void test06_futureTimestampDatabaseTriggerEffective() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                             "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                             "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                             "verification_status, idempotency_key, created_at) " +
                             "VALUES (?, ?, NULL, 'p', 's', 10.00, 'USD', 10.00, 'USD', 1.0, 'IDENTITY', " +
                             "date_trunc('second', NOW()), date_trunc('second', NOW() + INTERVAL '1 hour'), " +
                             "'LIVE', 'VERIFIED', ?, date_trunc('second', NOW()))")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, productId);
            ps.setString(3, "d".repeat(64));
            SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
            assertEquals("23514", ex.getSQLState());
        }
    }

    @Test
    @Order(7)
    @DisplayName("34-38. Analytical isolation excludes SIMULATED & UNVERIFIED; schema and price_histories unchanged")
    void test07_analyticalIsolationAndSchemaIntegrity() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        // Persist a SIMULATED / UNVERIFIED observation and a LIVE / UNVERIFIED observation
        Instant tSim = FIXED_NOW.minus(3, ChronoUnit.HOURS);
        NormalizedPriceObservation simulated = normalizationService.normalizeAndValidate(
                new CollectedPriceObservation(productId, sellerId, DeterministicMockFeedAdapter.PROVIDER_ID, "mock://1",
                        new BigDecimal("110.00"), "USD", tSim, "SIMULATED", "UNVERIFIED"),
                true
        );
        assertTrue(ingestionService.persistIdempotently(simulated));

        Instant tUnverified = FIXED_NOW.minus(4, ChronoUnit.HOURS);
        NormalizedPriceObservation unverified = normalizationService.normalizeAndValidate(
                new CollectedPriceObservation(productId, sellerId, "other-feed", "src-unv",
                        new BigDecimal("111.00"), "USD", tUnverified, "LIVE", "UNVERIFIED"),
                false
        );
        assertTrue(ingestionService.persistIdempotently(unverified));

        // Total rows for product = 5 (1 LIVE/VERIFIED + 2 OFFLINE_SNAPSHOT/VERIFIED + 1 SIMULATED/UNVERIFIED + 1 LIVE/UNVERIFIED)
        assertEquals(5, countObservationsForProduct(productId));

        // Eligible analytical query (provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED') = 3
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM price_observations " +
                             "WHERE product_id = ? AND provenance_type != 'SIMULATED' AND verification_status = 'VERIFIED'")) {
            ps.setObject(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(3, rs.getInt(1), "Simulated and unverified rows must contribute 0 to analytical count N");
            }
        }

        // price_histories unchanged
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*), MIN(new_price) FROM price_histories WHERE id = ?")) {
            ps.setObject(1, priceHistoryId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
                assertEquals(0, new BigDecimal("95.00").compareTo(rs.getBigDecimal(2)));
            }
        }
    }

    private int countObservationsForProduct(UUID prodId) throws SQLException {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM price_observations WHERE product_id = ?")) {
            ps.setObject(1, prodId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }
}
