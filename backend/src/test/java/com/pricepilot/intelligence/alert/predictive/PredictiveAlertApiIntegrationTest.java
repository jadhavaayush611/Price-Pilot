package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.forecast.evaluation.CalibrationStatus;
import com.pricepilot.forecast.evaluation.CalibrationTier;
import com.pricepilot.intelligence.analytics.engine.PurchaseSignalGenerator;
import com.pricepilot.intelligence.analytics.model.PurchaseSignal;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.security.UserPrincipal;
import com.pricepilot.user.Role;
import com.pricepilot.user.UserEntity;
import com.pricepilot.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PredictiveAlertApiIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private PredictiveAlertService predictiveAlertService;
    @Autowired private PredictiveAlertRepository alertRepository;
    @Autowired private PredictiveAlertOutboxRepository outboxRepository;
    @Autowired private PredictiveAlertRuleEvaluator ruleEvaluator;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private UserEntity userA;
    private UserEntity userB;
    private ProductEntity product;

    @BeforeEach
    void setUp() {
        userA = userRepository.saveAndFlush(UserEntity.builder()
                .email("wu08-a-" + UUID.randomUUID() + "@test.local")
                .password("hashed")
                .firstName("User")
                .lastName("A")
                .role(Role.USER)
                .enabled(true)
                .locked(false)
                .build());
        userB = userRepository.saveAndFlush(UserEntity.builder()
                .email("wu08-b-" + UUID.randomUUID() + "@test.local")
                .password("hashed")
                .firstName("User")
                .lastName("B")
                .role(Role.USER)
                .enabled(true)
                .locked(false)
                .build());
        product = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU08 Laptop")
                .brand("BrandX")
                .category("Laptop")
                .build());
    }

    @Test
    @DisplayName("Atomic creation, idempotency, worker retry/terminal transitions, and sweeper precedence")
    void lifecycleWorkerAndSweeperPrecedence() {
        var candidate = new PredictiveAlertRuleEvaluator.PredictiveAlertCandidate(
                7, new BigDecimal("90.00"), new BigDecimal("100.00"), new BigDecimal("88.00"),
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED,
                new BigDecimal("0.6500"), new BigDecimal("12.00"));

        var created1 = predictiveAlertService.createPredictiveAlertWithOutbox(userA, product, null, "cycle-1", candidate);
        var created2 = predictiveAlertService.createPredictiveAlertWithOutbox(userA, product, null, "cycle-1", candidate);
        assertTrue(created1.isPresent());
        assertTrue(created2.isPresent());
        assertEquals(created1.get().getId(), created2.get().getId());

        PredictiveAlertOutboxEntity outbox = outboxRepository.findByAlertId(created1.get().getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.PENDING, outbox.getStatus());
        assertEquals(0, outbox.getAttemptCount());

        // Test 4-step sweeper precedence using deterministic clock
        Instant t0 = Instant.parse("2026-12-02T12:00:00Z");
        outbox.setStatus(PredictiveAlertStatus.DELIVERING);
        outbox.setAttemptCount(1);
        outbox.setLeasedUntil(t0.minus(1, ChronoUnit.MINUTES));
        outboxRepository.saveAndFlush(outbox);
        // created_at is updatable=false in JPA; backdate via JDBC to test > 24h expiry precedence
        jdbcTemplate.update("UPDATE predictive_alert_outbox SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(t0.minus(25, ChronoUnit.HOURS)), outbox.getId());

        PredictiveAlertRevisionProvider revProvider = (pId, h) -> java.util.Optional.of(
                new PredictiveAlertRevisionProvider.ForecastRevisionSnapshot("cycle-2", new BigDecimal("70.00"), "BUY_NOW"));
        var sweeper = new PredictiveOutboxRecoverySweeper(
                outboxRepository, alertRepository, ruleEvaluator, revProvider, txManager, Clock.fixed(t0, ZoneOffset.UTC));
        assertEquals(1, sweeper.sweepExpiredLeases());
        assertEquals(PredictiveAlertStatus.EXPIRED, outboxRepository.findById(outbox.getId()).orElseThrow().getStatus());

        // Fresh alert (< 24h) with >= 3% shift -> SUPERSEDED beats retry
        outbox.setStatus(PredictiveAlertStatus.DELIVERING);
        outbox.setAttemptCount(1);
        outbox.setLeasedUntil(t0.minus(1, ChronoUnit.MINUTES));
        outboxRepository.saveAndFlush(outbox);
        jdbcTemplate.update("UPDATE predictive_alert_outbox SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(t0.minus(1, ChronoUnit.HOURS)), outbox.getId());
        assertEquals(1, sweeper.sweepExpiredLeases());
        assertEquals(PredictiveAlertStatus.SUPERSEDED, outboxRepository.findById(outbox.getId()).orElseThrow().getStatus());

        // Fresh alert with < 3% shift & same signal & attempt_count = 1 -> PENDING retry with 1m backoff
        PredictiveAlertRevisionProvider noShiftProvider = (pId, h) -> java.util.Optional.of(
                new PredictiveAlertRevisionProvider.ForecastRevisionSnapshot("cycle-2", new BigDecimal("87.50"), "WAIT"));
        var retrySweeper = new PredictiveOutboxRecoverySweeper(
                outboxRepository, alertRepository, ruleEvaluator, noShiftProvider, txManager, Clock.fixed(t0, ZoneOffset.UTC));
        var alertEntity = alertRepository.findById(created1.get().getId()).orElseThrow();
        alertEntity.setStatus(PredictiveAlertStatus.DELIVERING);
        alertRepository.saveAndFlush(alertEntity);
        outbox.setStatus(PredictiveAlertStatus.DELIVERING);
        outbox.setAttemptCount(1);
        outbox.setLeasedUntil(t0.minus(1, ChronoUnit.MINUTES));
        outboxRepository.saveAndFlush(outbox);
        retrySweeper.sweepExpiredLeases();
        PredictiveAlertOutboxEntity retried = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.PENDING, retried.getStatus());
        assertEquals(t0.plus(1, ChronoUnit.MINUTES), retried.getScheduledFor());

        // Attempt_count = 3 -> FAILED (MAX_ATTEMPTS_EXCEEDED)
        retried.setStatus(PredictiveAlertStatus.DELIVERING);
        retried.setAttemptCount(3);
        retried.setLeasedUntil(t0.minus(1, ChronoUnit.MINUTES));
        outboxRepository.saveAndFlush(retried);
        retrySweeper.sweepExpiredLeases();
        PredictiveAlertOutboxEntity failed = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.FAILED, failed.getStatus());
        assertEquals(PredictiveAlertOutboxEntity.FAILURE_MAX_ATTEMPTS, failed.getFailureReason());
    }

    @Test
    @DisplayName("API security & BOLA: unauthenticated rejected; owner reads/marks read; cross-user blocked")
    void apiSecurityAndBolaProtection() throws Exception {
        mockMvc.perform(get("/api/v1/alerts/predictive"))
                .andExpect(status().isUnauthorized());

        var candidate = new PredictiveAlertRuleEvaluator.PredictiveAlertCandidate(
                7, new BigDecimal("90.00"), new BigDecimal("100.00"), new BigDecimal("88.00"),
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, null, null);
        PredictiveAlertEntity alertA = predictiveAlertService
                .createPredictiveAlertWithOutbox(userA, product, null, "cycle-api-1", candidate)
                .orElseThrow();

        // Finalize delivery so alert becomes DELIVERED and API-visible (PENDING is not exposed)
        var outboxA = outboxRepository.findByAlertId(alertA.getId()).orElseThrow();
        outboxA.setStatus(PredictiveAlertStatus.DELIVERING);
        outboxA.setAttemptCount(1);
        outboxRepository.saveAndFlush(outboxA);
        var worker = new PredictiveOutboxWorker(
                outboxRepository, alertRepository, new PredictiveAlertDispatcher.InAppPredictiveAlertDispatcher(), txManager);
        worker.finalizeDeliveryInTx(outboxA.getId(), PredictiveAlertDispatcher.DispatchResult.delivered());

        UserPrincipal principalA = new UserPrincipal(userA.getId(), userA.getEmail(), userA.getPassword(), userA.getRole(), true, true);
        UserPrincipal principalB = new UserPrincipal(userB.getId(), userB.getEmail(), userB.getPassword(), userB.getRole(), true, true);

        var authA = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                principalA, null, principalA.getAuthorities());
        var authB = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                principalB, null, principalB.getAuthorities());

        mockMvc.perform(get("/api/v1/alerts/predictive").with(authentication(authA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(alertA.getId().toString()));

        mockMvc.perform(patch("/api/v1/alerts/predictive/" + alertA.getId() + "/read").with(authentication(authA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));

        // BOLA: User B cannot read or mark-read User A's alert
        mockMvc.perform(get("/api/v1/alerts/predictive/" + alertA.getId()).with(authentication(authB)))
                .andExpect(status().isNotFound());
        assertThrows(ResourceNotFoundException.class,
                () -> predictiveAlertService.markAsRead(alertA.getId(), userB.getId()));
    }

    @Test
    @DisplayName("Worker dispatch classifies retryable (1m -> 5m -> MAX_ATTEMPTS_EXCEEDED) and terminal errors")
    void workerRetryAndTerminalClassification() {
        var candidate = new PredictiveAlertRuleEvaluator.PredictiveAlertCandidate(
                7, new BigDecimal("90.00"), new BigDecimal("100.00"), new BigDecimal("88.00"),
                PurchaseSignal.WAIT, PurchaseSignalGenerator.ForecastEligibility.CONTINUOUS_CURVE_ELIGIBLE,
                CalibrationTier.TIER_1, CalibrationStatus.CALIBRATED, null, null);
        PredictiveAlertEntity alert = predictiveAlertService
                .createPredictiveAlertWithOutbox(userA, product, null, "cycle-worker-1", candidate)
                .orElseThrow();
        PredictiveAlertOutboxEntity outbox = outboxRepository.findByAlertId(alert.getId()).orElseThrow();

        Instant t0 = Instant.parse("2026-12-02T12:00:00Z");

        // Terminal HTTP 422 -> immediate FAILED (TERMINAL_ERROR)
        var worker = new PredictiveOutboxWorker(outboxRepository, alertRepository,
                (o, k) -> PredictiveAlertDispatcher.DispatchResult.fromHttpStatus(422, "UNPROCESSABLE"),
                txManager, Clock.fixed(t0, ZoneOffset.UTC));
        outbox.setStatus(PredictiveAlertStatus.DELIVERING);
        outbox.setAttemptCount(1);
        outboxRepository.saveAndFlush(outbox);
        worker.finalizeDeliveryInTx(outbox.getId(), PredictiveAlertDispatcher.DispatchResult.fromHttpStatus(422, "UNPROCESSABLE"));
        PredictiveAlertOutboxEntity afterTerminal = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.FAILED, afterTerminal.getStatus());
        assertEquals(PredictiveAlertOutboxEntity.FAILURE_TERMINAL_ERROR, afterTerminal.getFailureReason());

        // Retryable HTTP 503: attempt 1 -> PENDING + 1m; attempt 2 -> PENDING + 5m; attempt 3 -> FAILED (MAX_ATTEMPTS_EXCEEDED)
        outbox.setStatus(PredictiveAlertStatus.DELIVERING);
        outbox.setAttemptCount(1);
        outbox.setFailureReason(null);
        outboxRepository.saveAndFlush(outbox);
        worker.finalizeDeliveryInTx(outbox.getId(), PredictiveAlertDispatcher.DispatchResult.fromHttpStatus(503, "UNAVAILABLE"));
        PredictiveAlertOutboxEntity after1 = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.PENDING, after1.getStatus());
        assertEquals(t0.plus(1, ChronoUnit.MINUTES), after1.getScheduledFor());

        after1.setStatus(PredictiveAlertStatus.DELIVERING);
        after1.setAttemptCount(2);
        outboxRepository.saveAndFlush(after1);
        worker.finalizeDeliveryInTx(outbox.getId(), PredictiveAlertDispatcher.DispatchResult.timeout("READ_TIMEOUT"));
        PredictiveAlertOutboxEntity after2 = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.PENDING, after2.getStatus());
        assertEquals(t0.plus(5, ChronoUnit.MINUTES), after2.getScheduledFor());

        after2.setStatus(PredictiveAlertStatus.DELIVERING);
        after2.setAttemptCount(3);
        outboxRepository.saveAndFlush(after2);
        worker.finalizeDeliveryInTx(outbox.getId(), PredictiveAlertDispatcher.DispatchResult.fromHttpStatus(429, "RATE_LIMIT"));
        PredictiveAlertOutboxEntity after3 = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertEquals(PredictiveAlertStatus.FAILED, after3.getStatus());
        assertEquals(PredictiveAlertOutboxEntity.FAILURE_MAX_ATTEMPTS, after3.getFailureReason());
    }
}
