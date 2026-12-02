package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.exception.ResourceNotFoundException;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.user.UserEntity;
import com.pricepilot.watchlist.PriceWatchlistEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Transactional service for predictive alert creation, idempotent outbox enqueueing,
 * forecast-revision superseding, and BOLA-safe user queries (WU-08 / ADR-10).
 */
@Service
public class PredictiveAlertService {

    private final PredictiveAlertRepository alertRepository;
    private final PredictiveAlertOutboxRepository outboxRepository;
    private final PredictiveAlertRuleEvaluator ruleEvaluator;
    private final TransactionTemplate requiresNewTx;
    private final TransactionTemplate requiresNewReadOnlyTx;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public PredictiveAlertService(
            PredictiveAlertRepository alertRepository,
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRuleEvaluator ruleEvaluator,
            PlatformTransactionManager transactionManager) {
        this(alertRepository, outboxRepository, ruleEvaluator, transactionManager, Clock.systemUTC());
    }

    public PredictiveAlertService(
            PredictiveAlertRepository alertRepository,
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRuleEvaluator ruleEvaluator,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.alertRepository = alertRepository;
        this.outboxRepository = outboxRepository;
        this.ruleEvaluator = ruleEvaluator;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadOnlyTx = new TransactionTemplate(transactionManager);
        this.requiresNewReadOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadOnlyTx.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * Atomically creates a {@link PredictiveAlertEntity} and its {@link PredictiveAlertOutboxEntity}
     * in a single {@code REQUIRES_NEW} transaction. On concurrent {@link DataIntegrityViolationException},
     * the failed insert transaction rolls back cleanly and the competing row is queried in a fresh
     * read-only transaction (never on an aborted PostgreSQL transaction). Unrelated integrity errors
     * are re-thrown.
     */
    public Optional<PredictiveAlertEntity> createPredictiveAlertWithOutbox(
            UserEntity user,
            ProductEntity product,
            PriceWatchlistEntity watchlist,
            String forecastCycleId,
            PredictiveAlertRuleEvaluator.PredictiveAlertCandidate candidate) {
        if (user == null || product == null || forecastCycleId == null || forecastCycleId.isBlank() || candidate == null) {
            return Optional.empty();
        }

        try {
            return Optional.ofNullable(requiresNewTx.execute(status -> {
                Optional<PredictiveAlertEntity> existing = alertRepository
                        .findByUserIdAndProductIdAndHorizonDaysAndForecastCycleId(
                                user.getId(), product.getId(), candidate.horizonDays(), forecastCycleId);
                if (existing.isPresent()) {
                    return existing.get();
                }

                Instant now = clock.instant();
                UUID alertId = UUID.randomUUID();
                PredictiveAlertEntity alert = PredictiveAlertEntity.builder()
                        .id(alertId)
                        .user(user)
                        .product(product)
                        .watchlist(watchlist)
                        .horizonDays(candidate.horizonDays())
                        .forecastCycleId(forecastCycleId)
                        .targetPrice(candidate.targetPrice())
                        .currentPrice(candidate.currentPrice())
                        .predictedPrice(candidate.predictedPrice())
                        .timingSignal(candidate.timingSignal().name())
                        .forecastEligibility(candidate.forecastEligibility().name())
                        .calibrationTier(candidate.calibrationTier().name())
                        .probabilityCalibrationStatus(candidate.probabilityCalibrationStatus().name())
                        .dropProbability(candidate.dropProbability())
                        .expectedSavings(candidate.expectedSavings())
                        .status(PredictiveAlertStatus.PENDING)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();

                PredictiveAlertEntity savedAlert = alertRepository.saveAndFlush(alert);

                String idempotencyKey = PredictiveAlertOutboxEntity.buildIdempotencyKey(
                        savedAlert.getId(), forecastCycleId, PredictiveAlertOutboxEntity.CHANNEL_IN_APP);

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("alertId", savedAlert.getId().toString());
                payload.put("userId", user.getId().toString());
                payload.put("productId", product.getId().toString());
                payload.put("horizonDays", candidate.horizonDays());
                payload.put("forecastCycleId", forecastCycleId);
                payload.put("targetPrice", candidate.targetPrice());
                payload.put("currentPrice", candidate.currentPrice());
                payload.put("predictedPrice", candidate.predictedPrice());
                payload.put("timingSignal", candidate.timingSignal().name());
                payload.put("calibrationTier", candidate.calibrationTier().name());
                payload.put("probabilityCalibrationStatus", candidate.probabilityCalibrationStatus().name());
                if (candidate.dropProbability() != null) {
                    payload.put("dropProbability", candidate.dropProbability());
                }
                if (candidate.expectedSavings() != null) {
                    payload.put("expectedSavings", candidate.expectedSavings());
                }

                PredictiveAlertOutboxEntity outbox = PredictiveAlertOutboxEntity.builder()
                        .id(UUID.randomUUID())
                        .alert(savedAlert)
                        .userId(user.getId())
                        .channel(PredictiveAlertOutboxEntity.CHANNEL_IN_APP)
                        .forecastCycleId(forecastCycleId)
                        .idempotencyKey(idempotencyKey)
                        .status(PredictiveAlertStatus.PENDING)
                        .attemptCount(0)
                        .scheduledFor(null) // Immediate eligibility
                        .payloadJson(payload)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();

                outboxRepository.saveAndFlush(outbox);
                return savedAlert;
            }));
        } catch (DataIntegrityViolationException | jakarta.persistence.PersistenceException ex) {
            // Query in a fresh transaction so PostgreSQL never sees an aborted-transaction state (25P02)
            Optional<PredictiveAlertEntity> concurrent = requiresNewReadOnlyTx.execute(status ->
                    alertRepository.findByUserIdAndProductIdAndHorizonDaysAndForecastCycleId(
                            user.getId(), product.getId(), candidate.horizonDays(), forecastCycleId));
            if (concurrent != null && concurrent.isPresent()) {
                return concurrent;
            }
            throw ex;
        }
    }

    /**
     * Supersedes active PENDING/DELIVERING alerts for a product/horizon if the new forecast
     * shifts >= 3% or changes timing signal. Uses pessimistic row locks to avoid racing delivery.
     */
    @Transactional
    public int supersedeStaleAlerts(
            UUID productId,
            int horizonDays,
            BigDecimal newPredictedPrice,
            String newTimingSignal) {
        List<PredictiveAlertEntity> active =
                alertRepository.findActivePendingOrDeliveringByProductAndHorizon(productId, horizonDays);
        int count = 0;
        Instant now = clock.instant();
        for (PredictiveAlertEntity candidate : active) {
            PredictiveAlertEntity lockedAlert = alertRepository.findByIdForUpdate(candidate.getId()).orElse(null);
            if (lockedAlert == null
                    || (lockedAlert.getStatus() != PredictiveAlertStatus.PENDING
                    && lockedAlert.getStatus() != PredictiveAlertStatus.DELIVERING)) {
                continue;
            }
            if (!ruleEvaluator.shouldSupersede(
                    lockedAlert.getPredictedPrice(), lockedAlert.getTimingSignal(),
                    newPredictedPrice, newTimingSignal)) {
                continue;
            }
            PredictiveAlertOutboxEntity outbox = outboxRepository.findByAlertId(lockedAlert.getId()).orElse(null);
            if (outbox != null) {
                PredictiveAlertOutboxEntity lockedOutbox = outboxRepository.findByIdForUpdate(outbox.getId()).orElse(null);
                if (lockedOutbox != null
                        && (lockedOutbox.getStatus() == PredictiveAlertStatus.PENDING
                        || lockedOutbox.getStatus() == PredictiveAlertStatus.DELIVERING)) {
                    lockedOutbox.setStatus(PredictiveAlertStatus.SUPERSEDED);
                    lockedOutbox.setLeasedUntil(null);
                    lockedOutbox.setUpdatedAt(now);
                    outboxRepository.save(lockedOutbox);
                }
            }
            lockedAlert.setStatus(PredictiveAlertStatus.SUPERSEDED);
            lockedAlert.setUpdatedAt(now);
            alertRepository.save(lockedAlert);
            count++;
        }
        return count;
    }

    @Transactional(readOnly = true)
    public Page<PredictiveAlertResponseDTO> getUserAlerts(UUID userId, Pageable pageable) {
        return alertRepository.findAllByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(PredictiveAlertResponseDTO::fromEntity);
    }

    @Transactional(readOnly = true)
    public PredictiveAlertResponseDTO getUserAlert(UUID alertId, UUID userId) {
        PredictiveAlertEntity alert = alertRepository.findByIdAndUserId(alertId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Predictive alert not found: " + alertId));
        return PredictiveAlertResponseDTO.fromEntity(alert);
    }

    @Transactional
    public PredictiveAlertResponseDTO markAsRead(UUID alertId, UUID userId) {
        PredictiveAlertEntity alert = alertRepository.findByIdAndUserId(alertId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Predictive alert not found: " + alertId));
        alert.markAsRead(clock.instant());
        return PredictiveAlertResponseDTO.fromEntity(alertRepository.save(alert));
    }
}
