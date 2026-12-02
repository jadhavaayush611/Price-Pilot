package com.pricepilot.intelligence.alert.predictive;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Concurrency-safe transactional outbox worker (WU-08 / ADR-10).
 * <p>
 * Claims ONLY due {@code PENDING} rows ({@code scheduled_for IS NULL OR scheduled_for <= NOW()})
 * using PostgreSQL {@code LIMIT 1 FOR UPDATE SKIP LOCKED}, acquires a 5-minute lease,
 * dispatches via {@link PredictiveAlertDispatcher} with {@code idempotency_key}, and
 * finalizes state transitions in a separate locked transaction.
 */
@Component
public class PredictiveOutboxWorker {

    public static final Duration LEASE_DURATION = Duration.ofMinutes(5);
    public static final Duration BACKOFF_AFTER_ATTEMPT_1 = Duration.ofMinutes(1);
    public static final Duration BACKOFF_AFTER_ATTEMPT_2 = Duration.ofMinutes(5);

    private final PredictiveAlertOutboxRepository outboxRepository;
    private final PredictiveAlertRepository alertRepository;
    private final PredictiveAlertDispatcher dispatcher;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    @Autowired
    public PredictiveOutboxWorker(
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRepository alertRepository,
            PredictiveAlertDispatcher dispatcher,
            PlatformTransactionManager transactionManager) {
        this(outboxRepository, alertRepository, dispatcher, transactionManager, Clock.systemUTC());
    }

    public PredictiveOutboxWorker(
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRepository alertRepository,
            PredictiveAlertDispatcher dispatcher,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.outboxRepository = outboxRepository;
        this.alertRepository = alertRepository;
        this.dispatcher = dispatcher;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /**
     * Claims and processes at most one due PENDING outbox row.
     *
     * @return the finalized outbox ID if a row was claimed, or empty if none were due.
     */
    public Optional<UUID> processNextDue() {
        PredictiveAlertOutboxEntity claimed = claimNextDueInTx();
        if (claimed == null) {
            return Optional.empty();
        }

        PredictiveAlertDispatcher.DispatchResult outcome;
        try {
            outcome = dispatcher.dispatch(claimed, claimed.getIdempotencyKey());
            if (outcome == null) {
                outcome = PredictiveAlertDispatcher.DispatchResult.fromHttpStatus(500, "NULL_DISPATCH_RESULT");
            }
        } catch (Exception ex) {
            outcome = PredictiveAlertDispatcher.DispatchResult.timeout(ex.getMessage());
        }

        finalizeDeliveryInTx(claimed.getId(), outcome);
        return Optional.of(claimed.getId());
    }

    public PredictiveAlertOutboxEntity claimNextDueInTx() {
        return requiresNewTx.execute(status -> {
            Instant now = clock.instant();
            Instant leasedUntil = now.plus(LEASE_DURATION);
            Optional<PredictiveAlertOutboxEntity> claimedOpt = outboxRepository.claimNextDuePending(now, leasedUntil);
            if (claimedOpt.isEmpty()) {
                return null;
            }
            PredictiveAlertOutboxEntity claimed = claimedOpt.get();
            if (claimed.getAlert() != null) {
                alertRepository.findByIdForUpdate(claimed.getAlert().getId()).ifPresent(alert -> {
                    if (alert.getStatus() == PredictiveAlertStatus.PENDING) {
                        alert.setStatus(PredictiveAlertStatus.DELIVERING);
                        alert.setUpdatedAt(now);
                        alertRepository.save(alert);
                    }
                });
            }
            return claimed;
        });
    }

    void finalizeDeliveryInTx(UUID outboxId, PredictiveAlertDispatcher.DispatchResult outcome) {
        requiresNewTx.executeWithoutResult(status -> {
            Instant now = clock.instant();
            PredictiveAlertOutboxEntity outbox = outboxRepository.findByIdForUpdate(outboxId).orElse(null);
            if (outbox == null || outbox.getStatus() != PredictiveAlertStatus.DELIVERING) {
                // Respect concurrent SUPERSEDED / EXPIRED transitions without overwriting
                return;
            }
            PredictiveAlertEntity alert = outbox.getAlert() != null
                    ? alertRepository.findByIdForUpdate(outbox.getAlert().getId()).orElse(null)
                    : null;
            if (alert != null && alert.getStatus() == PredictiveAlertStatus.SUPERSEDED) {
                outbox.setStatus(PredictiveAlertStatus.SUPERSEDED);
                outbox.setLeasedUntil(null);
                outbox.setUpdatedAt(now);
                outboxRepository.save(outbox);
                return;
            }

            outbox.setLastHttpStatus(outcome.httpStatus());
            outbox.setLeasedUntil(null);
            outbox.setUpdatedAt(now);

            if (outcome.success()) {
                outbox.setStatus(PredictiveAlertStatus.DELIVERED);
                outbox.setDeliveredAt(now);
                outbox.setFailureReason(null);
                if (alert != null) {
                    alert.setStatus(PredictiveAlertStatus.DELIVERED);
                }
            } else if (outcome.terminal()) {
                outbox.setStatus(PredictiveAlertStatus.FAILED);
                outbox.setFailureReason(PredictiveAlertOutboxEntity.FAILURE_TERMINAL_ERROR);
                if (alert != null) {
                    alert.setStatus(PredictiveAlertStatus.FAILED);
                }
            } else if (outbox.getAttemptCount() < PredictiveAlertOutboxEntity.MAX_ATTEMPTS) {
                Duration backoff = computeBackoff(outbox.getAttemptCount());
                outbox.setStatus(PredictiveAlertStatus.PENDING);
                outbox.setScheduledFor(now.plus(backoff));
                outbox.setFailureReason(outcome.reason());
                if (alert != null) {
                    alert.setStatus(PredictiveAlertStatus.PENDING);
                }
            } else {
                outbox.setStatus(PredictiveAlertStatus.FAILED);
                outbox.setFailureReason(PredictiveAlertOutboxEntity.FAILURE_MAX_ATTEMPTS);
                if (alert != null) {
                    alert.setStatus(PredictiveAlertStatus.FAILED);
                }
            }

            outboxRepository.save(outbox);
            if (alert != null) {
                alert.setUpdatedAt(now);
                alertRepository.save(alert);
            }
        });
    }

    public static Duration computeBackoff(int attemptCount) {
        return attemptCount <= 1 ? BACKOFF_AFTER_ATTEMPT_1 : BACKOFF_AFTER_ATTEMPT_2;
    }
}
