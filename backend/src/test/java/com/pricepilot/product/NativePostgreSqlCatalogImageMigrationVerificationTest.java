package com.pricepilot.product;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Mandatory Native PostgreSQL Verification Suite for WU-02 (Flyway V1.22).
 * Executes against an isolated disposable PostgreSQL database (pricepilot_wu02_verification).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlCatalogImageMigrationVerificationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU02_DB", "pricepilot_wu02_verification");
    private static final String PG_USER = System.getenv().getOrDefault("PG_USER", "nextround_user");
    private static final String PG_PASSWORD = System.getenv().getOrDefault("PG_PASSWORD", "nextround_password");

    private static final String GUARDED_ROLLBACK_SQL = """
            UPDATE products p
            SET image_url = b.original_image_url
            FROM catalog_image_repair_audit_v1_22 b
            WHERE p.id = b.product_id
              AND p.image_url = b.replacement_image_url
            """;

    private static PGSimpleDataSource dataSource;
    private static boolean postgresAvailable = false;

    private static final Map<String, UUID> seededIds = new LinkedHashMap<>();
    private static UUID priceHistoryId;
    private static UUID priceObservationId;
    private static UUID sellerId;
    private static int preMigrationProductCount;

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
            System.err.println("Skipping WU-02 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
            System.err.println("Failed connecting to isolated WU-02 DB: " + e.getMessage());
        }
    }

    @Test
    @Order(1)
    @DisplayName("1. Clean baseline migrates through V1.21, seeds catalog/history/observations, and upgrades to V1.22")
    void test01_migrateToV121SeedCatalogAndUpgradeToV122() throws Exception {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        Flyway flywayV121 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("1.21")
                .load();
        MigrateResult res121 = flywayV121.migrate();
        assertTrue(res121.success);
        assertEquals("1.21", res121.targetSchemaVersion);

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Eligible NULL
                insertProduct(conn, "null_oneplus12", "OnePlus 12", "OnePlus", "Smartphone", null);
                // Eligible empty
                insertProduct(conn, "empty_xiaomi14u", "Xiaomi 14 Ultra", "Xiaomi", "Smartphone", "");
                // Eligible whitespace-only
                insertProduct(conn, "ws_s24", "Samsung Galaxy S24", "Samsung", "Smartphone", "   \t  ");
                // Eligible via.placeholder.com
                insertProduct(conn, "ph_via_pixel8", "Google Pixel 8", "Google", "Smartphone", "https://via.placeholder.com/300x300");
                // Eligible generic placeholder (case-insensitive + surrounding whitespace)
                insertProduct(conn, "ph_word_moto", "Motorola Edge 50 Ultra", "Motorola", "Smartphone", "  https://cdn.example.com/PLACEHOLDER-img.png  ");
                // Eligible default-product
                insertProduct(conn, "ph_default_xperia", "Sony Xperia 1 VI", "Sony", "Smartphone", "http://assets.local/images/default-product.png");
                // Eligible case + whitespace natural key normalization
                insertProduct(conn, "ws_nk_xps15", "  dELL xPs 15  ", "  DeLl ", "Laptop", null);

                // Preserved curated HTTPS photograph
                insertProduct(conn, "curated_iphone15pro", "iPhone 15 Pro", "Apple", "Smartphone",
                        "https://upload.wikimedia.org/wikipedia/commons/1/19/Apple_iPhone_15_Pro.jpg");
                // Preserved legitimate custom URL
                insertProduct(conn, "custom_zfold5", "Samsung Galaxy Z Fold 5", "Samsung", "Smartphone",
                        "https://cdn.custom-retailer.example/fold5.webp");
                // Preserved non-HTTPS legacy custom URL (must NOT be overwritten)
                insertProduct(conn, "legacy_zflip5", "Samsung Galaxy Z Flip 5", "Samsung", "Smartphone",
                        "http://legacy.example.com/flip5.jpg");

                // Eligible URL but missing verified asset
                insertProduct(conn, "unmapped_gadget", "Unmapped Future Gadget", "UnknownBrand", "Accessory", null);

                // Ambiguous duplicate normalized natural keys (both must be skipped and logged)
                insertProduct(conn, "dup_12r_a", "OnePlus 12R", "OnePlus", "Smartphone", null);
                insertProduct(conn, "dup_12r_b", "  oneplus 12r ", " ONEPLUS ", "Smartphone", "https://via.placeholder.com/150");

                // Seed seller, price_histories, and price_observations to verify zero side-effects
                sellerId = UUID.randomUUID();
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sellers (id, name, created_at, updated_at) VALUES (?, 'TestSeller', NOW(), NOW())")) {
                    ps.setObject(1, sellerId);
                    ps.executeUpdate();
                }

                priceHistoryId = UUID.randomUUID();
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO price_histories (id, product_id, seller_id, old_price, new_price, price_difference, change_percentage, changed_at, created_at, updated_at) " +
                                "VALUES (?, ?, ?, 849.00, 799.00, -50.00, -5.89, NOW(), NOW(), NOW())")) {
                    ps.setObject(1, priceHistoryId);
                    ps.setObject(2, seededIds.get("null_oneplus12"));
                    ps.setObject(3, sellerId);
                    ps.executeUpdate();
                }

                priceObservationId = UUID.randomUUID();
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO price_observations (id, product_id, seller_id, observed_at, raw_price, raw_currency, " +
                                "canonical_price, canonical_currency, exchange_rate, exchange_rate_source, exchange_rate_timestamp, " +
                                "provenance_type, provider_id, source_identifier, verification_status, idempotency_key, created_at) " +
                                "VALUES (?, ?, ?, ?, 799.00, 'USD', 799.00, 'USD', 1.0, 'IDENTITY', date_trunc('second', NOW()), 'OFFLINE_SNAPSHOT', 'SEED', 'wu02-seed-source', 'VERIFIED', 'wu02-test-obs', date_trunc('second', NOW()))")) {
                    ps.setObject(1, priceObservationId);
                    ps.setObject(2, seededIds.get("null_oneplus12"));
                    ps.setObject(3, sellerId);
                    ps.setTimestamp(4, Timestamp.from(Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS)));
                    ps.executeUpdate();
                }

                conn.commit();
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            }

            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM products")) {
                assertTrue(rs.next());
                preMigrationProductCount = rs.getInt(1);
                assertEquals(13, preMigrationProductCount);
            }
        }

        // Upgrade from V1.21 -> V1.22
        Flyway flywayV122 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("1.22")
                .load();
        MigrateResult res122 = flywayV122.migrate();
        assertTrue(res122.success);
        assertEquals("1.22", res122.targetSchemaVersion);
    }

    @Test
    @Order(2)
    @DisplayName("2. Repair eligibility, curated/custom preservation, and natural-key normalization")
    void test02_verifyRepairsAndPreservation() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            assertEquals("/products/smartphone-oneplus-12.svg", getProductImageUrl(conn, seededIds.get("null_oneplus12")));
            assertEquals("/products/smartphone-xiaomi-14-ultra.svg", getProductImageUrl(conn, seededIds.get("empty_xiaomi14u")));
            assertEquals("/products/smartphone-samsung-galaxy-s24.svg", getProductImageUrl(conn, seededIds.get("ws_s24")));
            assertEquals("/products/smartphone-google-pixel-8.svg", getProductImageUrl(conn, seededIds.get("ph_via_pixel8")));
            assertEquals("/products/smartphone-motorola-edge-50-ultra.svg", getProductImageUrl(conn, seededIds.get("ph_word_moto")));
            assertEquals("/products/smartphone-sony-xperia-1-vi.svg", getProductImageUrl(conn, seededIds.get("ph_default_xperia")));
            assertEquals("/products/laptop-dell-xps-15.svg", getProductImageUrl(conn, seededIds.get("ws_nk_xps15")));

            // Preserved URLs
            assertEquals("https://upload.wikimedia.org/wikipedia/commons/1/19/Apple_iPhone_15_Pro.jpg",
                    getProductImageUrl(conn, seededIds.get("curated_iphone15pro")));
            assertEquals("https://cdn.custom-retailer.example/fold5.webp",
                    getProductImageUrl(conn, seededIds.get("custom_zfold5")));
            assertEquals("http://legacy.example.com/flip5.jpg",
                    getProductImageUrl(conn, seededIds.get("legacy_zflip5")));

            // Missing asset untouched
            assertNull(getProductImageUrl(conn, seededIds.get("unmapped_gadget")));

            // Ambiguous duplicates untouched
            assertNull(getProductImageUrl(conn, seededIds.get("dup_12r_a")));
            assertEquals("https://via.placeholder.com/150", getProductImageUrl(conn, seededIds.get("dup_12r_b")));
        }
    }

    @Test
    @Order(3)
    @DisplayName("3. Audit and unresolved ambiguity tables record exact modified and skipped rows")
    void test03_verifyAuditAndUnresolvedTables() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {

            // Exact audit count = 7 repaired rows
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM catalog_image_repair_audit_v1_22")) {
                assertTrue(rs.next());
                assertEquals(7, rs.getInt(1));
            }

            // Original NULL preserved in audit table
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT original_image_url, replacement_image_url FROM catalog_image_repair_audit_v1_22 WHERE product_id = ?")) {
                ps.setObject(1, seededIds.get("null_oneplus12"));
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertNull(rs.getString("original_image_url"));
                    assertEquals("/products/smartphone-oneplus-12.svg", rs.getString("replacement_image_url"));
                }
            }

            // No audit entries for preserved/unmapped/ambiguous products
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM catalog_image_repair_audit_v1_22 WHERE product_id IN (?, ?, ?, ?, ?, ?)")) {
                ps.setObject(1, seededIds.get("curated_iphone15pro"));
                ps.setObject(2, seededIds.get("custom_zfold5"));
                ps.setObject(3, seededIds.get("legacy_zflip5"));
                ps.setObject(4, seededIds.get("unmapped_gadget"));
                ps.setObject(5, seededIds.get("dup_12r_a"));
                ps.setObject(6, seededIds.get("dup_12r_b"));
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getInt(1));
                }
            }

            // Unresolved table has exactly the 2 duplicate natural-key rows
            try (ResultSet rs = st.executeQuery(
                    "SELECT product_id, normalized_natural_key, reason FROM catalog_image_repair_unresolved_v1_22")) {
                List<UUID> unresolvedIds = new ArrayList<>();
                while (rs.next()) {
                    unresolvedIds.add(UUID.fromString(rs.getString("product_id")));
                    assertEquals("oneplus 12r | oneplus", rs.getString("normalized_natural_key"));
                    assertEquals("AMBIGUOUS_DUPLICATE_PRODUCT_NATURAL_KEY", rs.getString("reason"));
                }
                assertThat(unresolvedIds).containsExactlyInAnyOrder(
                        seededIds.get("dup_12r_a"),
                        seededIds.get("dup_12r_b")
                );
            }
        }
    }

    @Test
    @Order(4)
    @DisplayName("4. Data integrity: product counts, non-image columns, price_histories, and price_observations unchanged")
    void test04_verifyDataIntegrityAndNonInterference() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM products")) {
                assertTrue(rs.next());
                assertEquals(preMigrationProductCount, rs.getInt(1));
            }

            // Verify non-image columns preserved on whitespace-normalized product
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT name, brand, category FROM products WHERE id = ?")) {
                ps.setObject(1, seededIds.get("ws_nk_xps15"));
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("  dELL xPs 15  ", rs.getString("name"));
                    assertEquals("  DeLl ", rs.getString("brand"));
                    assertEquals("Laptop", rs.getString("category"));
                }
            }

            // Verify price_histories unchanged
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT old_price, new_price FROM price_histories WHERE id = ?")) {
                ps.setObject(1, priceHistoryId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, new BigDecimal("849.00").compareTo(rs.getBigDecimal("old_price")));
                    assertEquals(0, new BigDecimal("799.00").compareTo(rs.getBigDecimal("new_price")));
                }
            }

            // Verify price_observations unchanged
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT canonical_price, canonical_currency, provenance_type FROM price_observations WHERE id = ?")) {
                ps.setObject(1, priceObservationId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, new BigDecimal("799.00").compareTo(rs.getBigDecimal("canonical_price")));
                    assertEquals("USD", rs.getString("canonical_currency"));
                    assertEquals("OFFLINE_SNAPSHOT", rs.getString("provenance_type"));
                }
            }
        }
    }

    @Test
    @Order(5)
    @DisplayName("5. Multiple asset candidates for one natural key are skipped and logged")
    void test05_verifyMultipleAssetCandidatesSkipped() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                UUID multiAssetProdId = UUID.randomUUID();
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO products (id, name, brand, category, image_url, archived, created_at, updated_at) " +
                                "VALUES (?, 'MultiAsset Item', 'TestBrand', 'Accessory', NULL, false, NOW(), NOW())")) {
                    ps.setObject(1, multiAssetProdId);
                    ps.executeUpdate();
                }

                // Run the exact Step 1 + Step 2 CTE pattern with a conflicting asset mapping
                String sql = """
                        WITH verified_mappings (normalized_name, normalized_brand, replacement_image_url) AS (
                            VALUES
                                ('multiasset item', 'testbrand', '/products/a.svg'),
                                ('multiasset item', 'testbrand', '/products/b.svg')
                        ),
                        mapping_counts AS (
                            SELECT normalized_name, normalized_brand, COUNT(*) AS candidate_count
                            FROM verified_mappings
                            GROUP BY normalized_name, normalized_brand
                        ),
                        natural_key_counts AS (
                            SELECT LOWER(TRIM(name)) AS normalized_name, LOWER(TRIM(brand)) AS normalized_brand, COUNT(*) AS product_count
                            FROM products
                            WHERE name IS NOT NULL AND TRIM(name) <> '' AND brand IS NOT NULL AND TRIM(brand) <> ''
                            GROUP BY LOWER(TRIM(name)), LOWER(TRIM(brand))
                        )
                        INSERT INTO catalog_image_repair_unresolved_v1_22
                            (product_id, product_name, product_brand, normalized_natural_key, reason, recorded_at)
                        SELECT p.id, p.name, p.brand, LOWER(TRIM(p.name)) || ' | ' || LOWER(TRIM(p.brand)),
                               'AMBIGUOUS_MULTIPLE_ASSET_CANDIDATES', CURRENT_TIMESTAMP
                        FROM products p
                        JOIN natural_key_counts nkc ON nkc.normalized_name = LOWER(TRIM(p.name)) AND nkc.normalized_brand = LOWER(TRIM(p.brand))
                        JOIN mapping_counts mc ON mc.normalized_name = nkc.normalized_name AND mc.normalized_brand = nkc.normalized_brand
                        WHERE mc.candidate_count > 1
                        ON CONFLICT (product_id) DO NOTHING
                        """;
                try (Statement st = conn.createStatement()) {
                    st.executeUpdate(sql);
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT reason FROM catalog_image_repair_unresolved_v1_22 WHERE product_id = ?")) {
                    ps.setObject(1, multiAssetProdId);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals("AMBIGUOUS_MULTIPLE_ASSET_CANDIDATES", rs.getString("reason"));
                    }
                }
                assertNull(getProductImageUrl(conn, multiAssetProdId));
            } finally {
                conn.rollback();
            }
        }
    }

    @Test
    @Order(6)
    @DisplayName("6. Idempotency: re-running V1.22 repair logic creates zero duplicate audit rows and preserves URLs")
    void test06_verifyIdempotency() throws Exception {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        String migrationSql = readV122Sql();
        // Extract Step 2 (from "-- Step 2:" onward)
        int step2Idx = migrationSql.indexOf("-- Step 2:");
        assertTrue(step2Idx > 0);
        String step2Sql = migrationSql.substring(step2Idx);

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            int inserted = st.executeUpdate(step2Sql);
            assertEquals(0, inserted, "Re-running repair CTE must insert 0 new audit rows");

            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM catalog_image_repair_audit_v1_22")) {
                assertTrue(rs.next());
                assertEquals(7, rs.getInt(1));
            }
        }
    }

    @Test
    @Order(7)
    @DisplayName("7. Transaction atomicity: failure rolls back both product update and audit insert")
    void test07_verifyTransactionAtomicityOnFailure() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE products SET image_url = '/products/should-rollback.svg' WHERE id = ?")) {
                    ps.setObject(1, seededIds.get("curated_iphone15pro"));
                    ps.executeUpdate();
                }
                // Force duplicate PK error on audit table
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO catalog_image_repair_audit_v1_22 (product_id, original_image_url, replacement_image_url) " +
                                "VALUES (?, 'x', 'y')")) {
                    ps.setObject(1, seededIds.get("null_oneplus12"));
                    assertThrows(SQLException.class, ps::executeUpdate);
                }
            } finally {
                conn.rollback();
            }

            assertEquals("https://upload.wikimedia.org/wikipedia/commons/1/19/Apple_iPhone_15_Pro.jpg",
                    getProductImageUrl(conn, seededIds.get("curated_iphone15pro")));
        }
    }

    @Test
    @Order(8)
    @DisplayName("8. Guarded rollback restores unchanged rows (including NULL), preserves staff edits, and handles deleted products")
    void test08_verifyGuardedRollbackSafety() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Simulate staff edit on one repaired product after V1.22
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE products SET image_url = 'https://staff.example.com/custom-xiaomi.jpg' WHERE id = ?")) {
                    ps.setObject(1, seededIds.get("empty_xiaomi14u"));
                    ps.executeUpdate();
                }

                // Simulate deletion of another repaired product after V1.22
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM products WHERE id = ?")) {
                    ps.setObject(1, seededIds.get("ws_nk_xps15"));
                    ps.executeUpdate();
                }

                // Execute guarded rollback
                try (Statement st = conn.createStatement()) {
                    int restoredCount = st.executeUpdate(GUARDED_ROLLBACK_SQL);
                    // 7 repaired - 1 staff edited - 1 deleted = 5 restored
                    assertEquals(5, restoredCount);
                }

                // NULL original restored to NULL
                assertNull(getProductImageUrl(conn, seededIds.get("null_oneplus12")));
                // Placeholder originals restored
                assertEquals("   \t  ", getProductImageUrl(conn, seededIds.get("ws_s24")));
                assertEquals("https://via.placeholder.com/300x300", getProductImageUrl(conn, seededIds.get("ph_via_pixel8")));
                assertEquals("  https://cdn.example.com/PLACEHOLDER-img.png  ", getProductImageUrl(conn, seededIds.get("ph_word_moto")));
                assertEquals("http://assets.local/images/default-product.png", getProductImageUrl(conn, seededIds.get("ph_default_xperia")));

                // Staff edit preserved!
                assertEquals("https://staff.example.com/custom-xiaomi.jpg",
                        getProductImageUrl(conn, seededIds.get("empty_xiaomi14u")));

                // Curated & custom rows remain untouched
                assertEquals("https://upload.wikimedia.org/wikipedia/commons/1/19/Apple_iPhone_15_Pro.jpg",
                        getProductImageUrl(conn, seededIds.get("curated_iphone15pro")));
                assertEquals("https://cdn.custom-retailer.example/fold5.webp",
                        getProductImageUrl(conn, seededIds.get("custom_zfold5")));
            } finally {
                conn.rollback();
            }
        }
    }

    @Test
    @Order(9)
    @DisplayName("9. Clean baseline migrates from V1.0 directly through V1.22 on a fresh schema")
    void test09_verifyCleanBaselineToV122OnFreshSchema() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("CREATE SCHEMA clean_v122_test");
        }

        Flyway cleanFlyway = Flyway.configure()
                .dataSource(dataSource)
                .schemas("clean_v122_test")
                .locations("classpath:db/migration")
                .target("1.22")
                .load();
        MigrateResult result = cleanFlyway.migrate();
        assertTrue(result.success);
        assertEquals("1.22", result.targetSchemaVersion);
    }

    private static void insertProduct(Connection conn, String key, String name, String brand, String category, String imageUrl)
            throws SQLException {
        UUID id = UUID.randomUUID();
        seededIds.put(key, id);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO products (id, name, brand, category, image_url, archived, created_at, updated_at) " +
                        "VALUES (?, ?, ?, ?, ?, false, NOW(), NOW())")) {
            ps.setObject(1, id);
            ps.setString(2, name);
            ps.setString(3, brand);
            ps.setString(4, category);
            if (imageUrl == null) {
                ps.setNull(5, Types.VARCHAR);
            } else {
                ps.setString(5, imageUrl);
            }
            ps.executeUpdate();
        }
    }

    private static String getProductImageUrl(Connection conn, UUID id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT image_url FROM products WHERE id = ?")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Product must exist: " + id);
                return rs.getString("image_url");
            }
        }
    }

    private static String readV122Sql() throws Exception {
        Path p = Paths.get("src/main/resources/db/migration/V1.22__patch_catalog_product_image_urls.sql");
        if (!Files.exists(p)) {
            p = Paths.get("backend/src/main/resources/db/migration/V1.22__patch_catalog_product_image_urls.sql");
        }
        return Files.readString(p, StandardCharsets.UTF_8);
    }
}
