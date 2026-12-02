package com.pricepilot.shoppingplan;

import com.pricepilot.analytics.dto.ProductAnalyticsResponseDTO;
import com.pricepilot.intelligence.analytics.PriceAnalyticsService;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.simulation.PriceSimulationEngine;
import com.pricepilot.user.UserRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.Mockito;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;

/**
 * Native PostgreSQL 17 integration test for WU-09 (Flyway V1.26):
 * schema constraints, Hibernate ddl-auto=validate, and FOR UPDATE serialization
 * between concurrent recalculation and item mutation.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlShoppingPlanIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU09_DB", "pricepilot_wu09_verification");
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
            System.err.println("Skipping WU-09 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
        } catch (SQLException e) {
            return;
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        assertEquals("1.26", result.targetSchemaVersion);
    }

    @Test
    @Order(1)
    void enforcesSchemaCheckUniqueAndForeignKeyConstraints() throws Exception {
        assumeTrue(postgresAvailable, "PostgreSQL not available");

        UUID userId = UUID.randomUUID();
        UUID product1Id = UUID.randomUUID();
        UUID product2Id = UUID.randomUUID();
        UUID plan1Id = UUID.randomUUID();
        UUID plan2Id = UUID.randomUUID();

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO users (id, email, password, first_name, last_name, role, enabled, locked, created_at, updated_at) " +
                            "VALUES (?, ?, 'hash', 'Test', 'User', 'USER', true, false, now(), now())")) {
                ps.setObject(1, userId);
                ps.setString(2, "wu09-pg-" + userId + "@test.local");
                ps.executeUpdate();
            }

            for (UUID pid : new UUID[]{product1Id, product2Id}) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO products (id, name, category, archived, created_at, updated_at) " +
                                "VALUES (?, ?, 'Electronics', false, now(), now())")) {
                    ps.setObject(1, pid);
                    ps.setString(2, "Product " + pid);
                    ps.executeUpdate();
                }
            }

            // Invalid plan status CANCELLED -> 23514 CHECK violation
            SQLException badPlanStatus = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plans (id, user_id, name, status, currency, total_estimated_cost) " +
                                "VALUES (?, ?, 'Bad', 'CANCELLED', 'USD', 0.00)")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, userId);
                    ps.executeUpdate();
                }
            });
            assertEquals("23514", badPlanStatus.getSQLState());

            // Non-USD currency -> 23514 CHECK violation
            SQLException badCurrency = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plans (id, user_id, name, status, currency, total_estimated_cost) " +
                                "VALUES (?, ?, 'EuroPlan', 'DRAFT', 'EUR', 0.00)")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, userId);
                    ps.executeUpdate();
                }
            });
            assertEquals("23514", badCurrency.getSQLState());

            // Nonexistent user FK -> 23503
            SQLException badUserFk = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plans (id, user_id, name, status, currency, total_estimated_cost) " +
                                "VALUES (?, ?, 'Orphan', 'DRAFT', 'USD', 0.00)")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, UUID.randomUUID());
                    ps.executeUpdate();
                }
            });
            assertEquals("23503", badUserFk.getSQLState());

            // Valid plans
            for (UUID plId : new UUID[]{plan1Id, plan2Id}) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plans (id, user_id, name, status, currency, total_estimated_cost) " +
                                "VALUES (?, ?, 'Valid Plan', 'ACTIVE', 'USD', 0.00)")) {
                    ps.setObject(1, plId);
                    ps.setObject(2, userId);
                    ps.executeUpdate();
                }
            }

            // Invalid item status REJECTED -> 23514
            SQLException badItemStatus = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plan_items (id, plan_id, product_id, status, quantity, currency) " +
                                "VALUES (?, ?, ?, 'REJECTED', 1, 'USD')")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, plan1Id);
                    ps.setObject(3, product1Id);
                    ps.executeUpdate();
                }
            });
            assertEquals("23514", badItemStatus.getSQLState());

            // Quantity <= 0 -> 23514
            SQLException badQty = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plan_items (id, plan_id, product_id, status, quantity, currency) " +
                                "VALUES (?, ?, ?, 'PENDING_PRICE_DROP', 0, 'USD')")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, plan1Id);
                    ps.setObject(3, product1Id);
                    ps.executeUpdate();
                }
            });
            assertEquals("23514", badQty.getSQLState());

            // Insert valid item in plan1
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shopping_plan_items (id, plan_id, product_id, status, quantity, currency) " +
                            "VALUES (?, ?, ?, 'PENDING_PRICE_DROP', 1, 'USD')")) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, plan1Id);
                ps.setObject(3, product1Id);
                ps.executeUpdate();
            }

            // Duplicate (plan1, product1) -> 23505
            SQLException duplicateItem = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shopping_plan_items (id, plan_id, product_id, status, quantity, currency) " +
                                "VALUES (?, ?, ?, 'PENDING_PRICE_DROP', 2, 'USD')")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, plan1Id);
                    ps.setObject(3, product1Id);
                    ps.executeUpdate();
                }
            });
            assertEquals("23505", duplicateItem.getSQLState());

            // Same product1 in plan2 succeeds
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shopping_plan_items (id, plan_id, product_id, status, quantity, currency) " +
                            "VALUES (?, ?, ?, 'PENDING_PRICE_DROP', 1, 'USD')")) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, plan2Id);
                ps.setObject(3, product1Id);
                ps.executeUpdate();
            }

            // Deleting a product referenced by shopping_plan_items is rejected (ON DELETE RESTRICT -> 23503)
            SQLException deleteReferencedProduct = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM products WHERE id = ?")) {
                    ps.setObject(1, product1Id);
                    ps.executeUpdate();
                }
            });
            assertEquals("23503", deleteReferencedProduct.getSQLState());
        }
    }

    @Test
    @Order(2)
    void hibernateDdlAutoValidateAndForUpdateConcurrencySerialization() throws Exception {
        assumeTrue(postgresAvailable, "PostgreSQL not available");

        LocalContainerEntityManagerFactoryBean emfBean = new LocalContainerEntityManagerFactoryBean();
        emfBean.setDataSource(dataSource);
        emfBean.setPackagesToScan("com.pricepilot");
        emfBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        emfBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect"
        ));
        emfBean.afterPropertiesSet();
        EntityManagerFactory emf = emfBean.getObject();
        assertNotNull(emf);

        try {
            JpaTransactionManager txManager = new JpaTransactionManager(emf);
            TransactionTemplate txTemplate = new TransactionTemplate(txManager);
            txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

            UUID userId = UUID.randomUUID();
            UUID sellerId = UUID.randomUUID();
            UUID product1Id = UUID.randomUUID();
            UUID product2Id = UUID.randomUUID();

            try (Connection conn = dataSource.getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO users (id, email, password, first_name, last_name, role, enabled, locked, created_at, updated_at) " +
                                "VALUES (?, ?, 'hash', 'Conc', 'User', 'USER', true, false, now(), now())")) {
                    ps.setObject(1, userId);
                    ps.setString(2, "wu09-conc-" + userId + "@test.local");
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sellers (id, name, website_url, created_at, updated_at) " +
                                "VALUES (?, ?, 'https://conc.example.com', now(), now())")) {
                    ps.setObject(1, sellerId);
                    ps.setString(2, "Conc Seller " + sellerId);
                    ps.executeUpdate();
                }
                for (UUID pid : new UUID[]{product1Id, product2Id}) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "INSERT INTO products (id, name, category, archived, created_at, updated_at) " +
                                    "VALUES (?, ?, 'Electronics', false, now(), now())")) {
                        ps.setObject(1, pid);
                        ps.setString(2, "Conc Product " + pid);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "INSERT INTO product_prices (id, product_id, seller_id, current_price, original_price, discount_percentage, last_updated, created_at, updated_at) " +
                                    "VALUES (?, ?, ?, 100.00, 120.00, 16.67, now(), now(), now())")) {
                        ps.setObject(1, UUID.randomUUID());
                        ps.setObject(2, pid);
                        ps.setObject(3, sellerId);
                        ps.executeUpdate();
                    }
                    for (int i = 3; i >= 1; i--) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "INSERT INTO price_observations (id, product_id, seller_id, provider_id, source_identifier, " +
                                        "raw_price, raw_currency, canonical_price, canonical_currency, exchange_rate, " +
                                        "exchange_rate_source, exchange_rate_timestamp, observed_at, provenance_type, " +
                                        "verification_status, idempotency_key, created_at) " +
                                        "VALUES (?, ?, ?, 'test-provider', 'src', ?, 'USD', ?, 'USD', 1.0, 'IDENTITY', " +
                                        "date_trunc('second', now()) - (? || ' days')::interval, date_trunc('second', now()) - (? || ' days')::interval, 'LIVE', 'VERIFIED', ?, date_trunc('second', now()))")) {
                            BigDecimal p = BigDecimal.valueOf(100 + i);
                            ps.setObject(1, UUID.randomUUID());
                            ps.setObject(2, pid);
                            ps.setObject(3, sellerId);
                            ps.setBigDecimal(4, p);
                            ps.setBigDecimal(5, p);
                            ps.setInt(6, i);
                            ps.setInt(7, i);
                            ps.setString(8, UUID.randomUUID().toString().replace("-", "") + "0".repeat(32));
                            ps.executeUpdate();
                        }
                    }
                }
            }

            PriceAnalyticsService analyticsMock = Mockito.mock(PriceAnalyticsService.class);
            Mockito.when(analyticsMock.getProductAnalytics(any())).thenAnswer(inv -> {
                UUID pid = inv.getArgument(0);
                return ProductAnalyticsResponseDTO.builder()
                        .productId(pid)
                        .currentPrice(new BigDecimal("100.00"))
                        .purchaseSignal(PurchaseSignal.BUY_NOW)
                        .build();
            });

            UUID createdPlanId = inTx(emf, svcFactory(analyticsMock), svc ->
                    svc.createPlan(userId, new CreateShoppingPlanRequestDTO("Concurrent Plan", null, new BigDecimal("500.00"))).id());
            inTx(emf, svcFactory(analyticsMock), svc ->
                    svc.addItem(userId, createdPlanId, new AddShoppingPlanItemRequestDTO(product1Id, 1, new BigDecimal("95.00"))));

            // Run concurrent recalculate + addItem on independent EntityManagers / DB connections
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);

            Callable<ShoppingPlanResponseDTO> recalcTask = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return inTx(emf, svcFactory(analyticsMock), svc -> svc.recalculatePlan(userId, createdPlanId));
            };

            Callable<ShoppingPlanResponseDTO> addItemTask = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return inTx(emf, svcFactory(analyticsMock), svc -> svc.addItem(
                        userId, createdPlanId, new AddShoppingPlanItemRequestDTO(product2Id, 2, new BigDecimal("90.00"))));
            };

            Future<ShoppingPlanResponseDTO> f1 = pool.submit(recalcTask);
            Future<ShoppingPlanResponseDTO> f2 = pool.submit(addItemTask);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();

            ShoppingPlanResponseDTO r1 = f1.get(15, TimeUnit.SECONDS);
            ShoppingPlanResponseDTO r2 = f2.get(15, TimeUnit.SECONDS);
            pool.shutdownNow();

            assertNotNull(r1);
            assertNotNull(r2);

            ShoppingPlanResponseDTO finalState = inTx(emf, svcFactory(analyticsMock), svc -> svc.getPlan(userId, createdPlanId));
            assertNotNull(finalState);
            assertEquals(2, finalState.items().size());
        } finally {
            emf.close();
            emfBean.destroy();
        }
    }

    private static java.util.function.Function<EntityManager, ShoppingPlanService> svcFactory(PriceAnalyticsService analytics) {
        return em -> {
            JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
            return new ShoppingPlanService(
                    factory.getRepository(ShoppingPlanRepository.class),
                    factory.getRepository(ShoppingPlanItemRepository.class),
                    factory.getRepository(UserRepository.class),
                    factory.getRepository(ProductRepository.class),
                    factory.getRepository(PriceObservationRepository.class),
                    new PriceSimulationEngine(),
                    analytics,
                    Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC));
        };
    }

    private static <T> T inTx(EntityManagerFactory emf,
                              java.util.function.Function<EntityManager, ShoppingPlanService> factory,
                              java.util.function.Function<ShoppingPlanService, T> work) {
        try (EntityManager em = emf.createEntityManager()) {
            em.getTransaction().begin();
            try {
                T res = work.apply(factory.apply(em));
                em.getTransaction().commit();
                return res;
            } catch (RuntimeException e) {
                if (em.getTransaction().isActive()) {
                    em.getTransaction().rollback();
                }
                throw e;
            }
        }
    }
}
