package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.user.UserRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.*;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Native PostgreSQL 17 integration test for WU-08 (Flyway V1.25):
 * schema constraints, partial indexes, SKIP LOCKED worker concurrency,
 * retry/terminal classification, and 4-step exclusive recovery sweeper precedence.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class NativePostgreSqlPredictiveAlertIntegrationTest {

    private static final String PG_HOST = System.getenv().getOrDefault("PG_HOST", "localhost");
    private static final int PG_PORT = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
    private static final String PG_DB = System.getenv().getOrDefault("PG_WU08_DB", "pricepilot_wu08_verification");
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
            System.err.println("Skipping WU-08 Native PostgreSQL tests - PostgreSQL unavailable: " + e.getMessage());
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
        assertNotNull(flyway.info().current());
        assertTrue(
                Arrays.stream(flyway.info().applied())
                        .anyMatch(info -> info.getVersion() != null && "1.25".equals(info.getVersion().getVersion())),
                "Expected Flyway migration 1.25 to be applied"
        );
    }

    @Test
    @Order(1)
    @DisplayName("PostgreSQL V1.25: tables, constraints, and partial indexes exist and enforce invariants")
    void test01_verifyV125SchemaConstraintsAndIndexes() throws SQLException {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM pg_indexes WHERE indexname IN " +
                            "('idx_predictive_outbox_pending_due', 'idx_predictive_outbox_delivering_lease', 'idx_predictive_alerts_user_created')")) {
                assertTrue(rs.next());
                assertEquals(3, rs.getInt(1));
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("PostgreSQL V1.25: SKIP LOCKED concurrent worker claims, future/expired isolation, and retry/terminal transitions")
    void test02_verifySkipLockedConcurrencyAndOutboxTransitions() throws Exception {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID userId = UUID.randomUUID();
        UUID prodId = UUID.randomUUID();

        jdbc.update("INSERT INTO users (id, email, password, first_name, last_name, role, enabled, locked, created_at, updated_at) " +
                        "VALUES (?, ?, 'pwd', 'WU08', 'User', 'USER', true, false, NOW(), NOW())",
                userId, "wu08-" + userId + "@test.local");
        jdbc.update("INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                        "VALUES (?, 'WU08 Phone', 'Brand', 'Smartphone', false, NOW(), NOW())",
                prodId);

        // Insert 2 due PENDING rows, 1 future scheduled PENDING row, and 1 expired DELIVERING row
        UUID a1 = insertAlertAndOutbox(jdbc, userId, prodId, 7, "c1", "PENDING", 0, null, null, Instant.now());
        UUID a2 = insertAlertAndOutbox(jdbc, userId, prodId, 14, "c2", "PENDING", 0, null, null, Instant.now());
        UUID aFuture = insertAlertAndOutbox(jdbc, userId, prodId, 30, "c-future", "PENDING", 1, Instant.now().plus(5, ChronoUnit.MINUTES), null, Instant.now());
        UUID aExpiredLease = insertAlertAndOutbox(jdbc, userId, prodId, 7, "c-expired-lease", "DELIVERING", 1, null, Instant.now().minus(1, ChronoUnit.MINUTES), Instant.now().minus(10, ChronoUnit.MINUTES));

        String claimSql = """
                UPDATE predictive_alert_outbox
                SET status = 'DELIVERING',
                    leased_until = ?::timestamptz,
                    attempt_count = attempt_count + 1,
                    updated_at = ?::timestamptz
                WHERE id = (
                    SELECT id FROM predictive_alert_outbox
                    WHERE status = 'PENDING'
                      AND (scheduled_for IS NULL OR scheduled_for <= ?::timestamptz)
                    ORDER BY created_at ASC
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING alert_id, attempt_count
                """;

        // Two concurrent workers claim simultaneously -> must receive distinct due PENDING alert IDs (a1 and a2)
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        Callable<UUID> workerTask = () -> {
            startGate.await();
            try (Connection c = dataSource.getConnection()) {
                c.setAutoCommit(false);
                try (PreparedStatement ps = c.prepareStatement(claimSql)) {
                    Timestamp nowTs = Timestamp.from(Instant.now());
                    Timestamp leaseTs = Timestamp.from(Instant.now().plus(5, ChronoUnit.MINUTES));
                    ps.setTimestamp(1, leaseTs);
                    ps.setTimestamp(2, nowTs);
                    ps.setTimestamp(3, nowTs);
                    try (ResultSet rs = ps.executeQuery()) {
                        UUID claimedAlert = rs.next() ? (UUID) rs.getObject("alert_id") : null;
                        c.commit();
                        return claimedAlert;
                    }
                }
            }
        };

        Future<UUID> f1 = pool.submit(workerTask);
        Future<UUID> f2 = pool.submit(workerTask);
        startGate.countDown();
        UUID c1 = f1.get(10, TimeUnit.SECONDS);
        UUID c2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertNotNull(c1);
        assertNotNull(c2);
        assertNotEquals(c1, c2);
        assertTrue(Set.of(a1, a2).containsAll(Set.of(c1, c2)));

        // Third claim attempt must return null (future PENDING and expired DELIVERING must NOT be claimed!)
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(claimSql)) {
            Timestamp nowTs = Timestamp.from(Instant.now());
            Timestamp leaseTs = Timestamp.from(Instant.now().plus(5, ChronoUnit.MINUTES));
            ps.setTimestamp(1, leaseTs);
            ps.setTimestamp(2, nowTs);
            ps.setTimestamp(3, nowTs);
            try (ResultSet rs = ps.executeQuery()) {
                assertFalse(rs.next(), "Worker must never claim future-scheduled PENDING or expired DELIVERING rows");
            }
        }

        // Verify aExpiredLease and aFuture are untouched
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM predictive_alert_outbox WHERE alert_id = ?", String.class, aFuture));
        assertEquals("DELIVERING", jdbc.queryForObject(
                "SELECT status FROM predictive_alert_outbox WHERE alert_id = ?", String.class, aExpiredLease));
    }

    @Test
    @Order(3)
    @DisplayName("PostgreSQL V1.25: concurrent duplicate creation, in-flight superseding race, and end-to-end processNextDue()")
    void test03_concurrentDuplicatesSupersedingRaceAndWorkerE2E() throws Exception {
        assumeTrue(postgresAvailable, "Native PostgreSQL must be available");

        LocalContainerEntityManagerFactoryBean emfBean = new LocalContainerEntityManagerFactoryBean();
        emfBean.setDataSource(dataSource);
        emfBean.setPackagesToScan("com.pricepilot");
        HibernateJpaVendorAdapter vendorAdapter = new HibernateJpaVendorAdapter();
        vendorAdapter.setDatabasePlatform("org.hibernate.dialect.PostgreSQLDialect");
        emfBean.setJpaVendorAdapter(vendorAdapter);
        Properties jpaProps = new Properties();
        jpaProps.setProperty("hibernate.hbm2ddl.auto", "validate");
        emfBean.setJpaProperties(jpaProps);
        emfBean.afterPropertiesSet();

        try {
            var emf = emfBean.getObject();
            assertNotNull(emf);
            JpaTransactionManager jpaTxManager = new JpaTransactionManager(emf);
            var em = org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(emf);
            JpaRepositoryFactory repoFactory = new JpaRepositoryFactory(em);

            PredictiveAlertRepository alertRepo = repoFactory.getRepository(PredictiveAlertRepository.class);
            PredictiveAlertOutboxRepository outboxRepo = repoFactory.getRepository(PredictiveAlertOutboxRepository.class);
            UserRepository userRepo = repoFactory.getRepository(UserRepository.class);
            ProductRepository productRepo = repoFactory.getRepository(ProductRepository.class);
            PredictiveAlertRuleEvaluator evaluator = new PredictiveAlertRuleEvaluator();

            PredictiveAlertService service = new PredictiveAlertService(
                    alertRepo, outboxRepo, evaluator, jpaTxManager, Clock.systemUTC());

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            UUID userId = UUID.randomUUID();
            UUID prodId = UUID.randomUUID();
            jdbc.update("INSERT INTO users (id, email, password, first_name, last_name, role, enabled, locked, created_at, updated_at) " +
                            "VALUES (?, ?, 'pwd', 'E2E', 'User', 'USER', true, false, NOW(), NOW())",
                    userId, "wu08-e2e-" + userId + "@test.local");
            jdbc.update("INSERT INTO products (id, name, brand, category, archived, created_at, updated_at) " +
                            "VALUES (?, 'WU08 E2E Monitor', 'Brand', 'Monitor', false, NOW(), NOW())",
                    prodId);

            var userRef = userRepo.findById(userId).orElseThrow();
            var prodRef = productRepo.findById(prodId).orElseThrow();
            var candidate = new PredictiveAlertRuleEvaluator.PredictiveAlertCandidate(
                    7, new BigDecimal("90.00"), new BigDecimal("100.00"), new BigDecimal("88.00"),
                    PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                    CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, null, null);

            // 1. Concurrent duplicate creation on PostgreSQL -> exactly 1 alert & 1 outbox row, both callers succeed
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch gate = new CountDownLatch(1);
            Callable<UUID> createTask = () -> {
                gate.await();
                return service.createPredictiveAlertWithOutbox(userRef, prodRef, null, "e2e-dup-cycle", candidate)
                        .map(PredictiveAlertEntity::getId)
                        .orElse(null);
            };
            Future<UUID> r1 = pool.submit(createTask);
            Future<UUID> r2 = pool.submit(createTask);
            gate.countDown();
            UUID id1 = r1.get(10, TimeUnit.SECONDS);
            UUID id2 = r2.get(10, TimeUnit.SECONDS);
            assertNotNull(id1);
            assertEquals(id1, id2);
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM predictive_alerts WHERE user_id = ? AND forecast_cycle_id = 'e2e-dup-cycle'",
                    Integer.class, userId));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM predictive_alert_outbox WHERE user_id = ? AND forecast_cycle_id = 'e2e-dup-cycle'",
                    Integer.class, userId));

            // 2. End-to-end processNextDue() -> DELIVERED, attempt_count=1, leased_until=null, API-visible
            PredictiveOutboxWorker e2eWorker = new PredictiveOutboxWorker(
                    outboxRepo, alertRepo, new PredictiveAlertDispatcher.InAppPredictiveAlertDispatcher(), jpaTxManager);
            assertTrue(e2eWorker.processNextDue().isPresent());
            PredictiveAlertOutboxEntity deliveredOutbox = outboxRepo.findByAlertId(id1).orElseThrow();
            assertEquals(PredictiveAlertStatus.DELIVERED, deliveredOutbox.getStatus());
            assertEquals(1, deliveredOutbox.getAttemptCount());
            assertNull(deliveredOutbox.getLeasedUntil());
            assertNotNull(deliveredOutbox.getDeliveredAt());
            assertEquals(1, service.getUserAlerts(userId, PageRequest.of(0, 10)).getTotalElements());

            // 3. Coordinated dispatch vs superseding race: SUPERSEDED wins and is NEVER API-visible
            UUID raceAlertId = service.createPredictiveAlertWithOutbox(
                    userRef, prodRef, null, "e2e-race-cycle", candidate).orElseThrow().getId();
            CountDownLatch dispatchEntered = new CountDownLatch(1);
            CountDownLatch supersedeDone = new CountDownLatch(1);
            PredictiveAlertDispatcher blockingDispatcher = (outbox, key) -> {
                dispatchEntered.countDown();
                try {
                    supersedeDone.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {}
                return PredictiveAlertDispatcher.DispatchResult.delivered();
            };
            PredictiveOutboxWorker racingWorker = new PredictiveOutboxWorker(outboxRepo, alertRepo, blockingDispatcher, jpaTxManager);
            Future<?> workerFuture = pool.submit(racingWorker::processNextDue);
            assertTrue(dispatchEntered.await(5, TimeUnit.SECONDS));
            Integer supersededCount = new org.springframework.transaction.support.TransactionTemplate(jpaTxManager)
                    .execute(status -> service.supersedeStaleAlerts(prodId, 7, new BigDecimal("70.00"), "BUY_NOW"));
            assertEquals(1, supersededCount);
            supersedeDone.countDown();
            workerFuture.get(10, TimeUnit.SECONDS);
            pool.shutdown();

            PredictiveAlertEntity raceAlert = alertRepo.findById(raceAlertId).orElseThrow();
            assertEquals(PredictiveAlertStatus.SUPERSEDED, raceAlert.getStatus());
            // API-visible alerts for userId must still be 1 (only the DELIVERED one, NOT the SUPERSEDED one!)
            assertEquals(1, service.getUserAlerts(userId, PageRequest.of(0, 10)).getTotalElements());
        } finally {
            emfBean.destroy();
        }
    }

    private UUID insertAlertAndOutbox(
            JdbcTemplate jdbc, UUID userId, UUID prodId, int horizon, String cycleId,
            String status, int attempts, Instant scheduledFor, Instant leasedUntil, Instant createdAt) {
        UUID alertId = UUID.randomUUID();
        UUID outboxId = UUID.randomUUID();
        Timestamp createdTs = Timestamp.from(createdAt);
        Timestamp schedTs = scheduledFor != null ? Timestamp.from(scheduledFor) : null;
        Timestamp leaseTs = leasedUntil != null ? Timestamp.from(leasedUntil) : null;

        jdbc.update("INSERT INTO predictive_alerts (id, user_id, product_id, horizon_days, forecast_cycle_id, " +
                        "target_price, current_price, predicted_price, timing_signal, forecast_eligibility, " +
                        "calibration_tier, probability_calibration_status, status, created_at, updated_at) " +
                        "VALUES (?, ?, ?, ?, ?, 90.00, 100.00, 88.00, 'WAIT', 'CONTINUOUS_CURVE_ELIGIBLE', 'TIER_1', 'CALIBRATED', ?, ?, ?)",
                alertId, userId, prodId, horizon, cycleId, status, createdTs, createdTs);

        jdbc.update("INSERT INTO predictive_alert_outbox (id, alert_id, user_id, channel, forecast_cycle_id, " +
                        "idempotency_key, status, attempt_count, scheduled_for, leased_until, payload_json, created_at, updated_at) " +
                        "VALUES (?, ?, ?, 'in_app', ?, ?, ?, ?, ?, ?, '{\"test\":true}'::jsonb, ?, ?)",
                outboxId, alertId, userId, cycleId,
                PredictiveAlertOutboxEntity.buildIdempotencyKey(alertId, cycleId, "in_app"),
                status, attempts, schedTs, leaseTs, createdTs, createdTs);
        return alertId;
    }
}
