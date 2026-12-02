package com.pricepilot.intelligence.alert.predictive;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Exclusive recovery sweeper for expired {@code DELIVERING} leases (WU-08 / ADR-10).
 * <p>
 * Processes only rows matching {@code status = 'DELIVERING' AND leased_until < NOW()}
 * under {@code FOR UPDATE SKIP LOCKED}, enforcing strict 4-step precedence:
 * <ol>
 *   <li>{@code created_at + 24h < NOW()} → {@code EXPIRED}</li>
 *   <li>Forecast shift ≥ 3% OR timing signal change → {@code SUPERSEDED}</li>
 *   <li>{@code attempt_count < 3} → {@code PENDING} with exponential backoff</li>
 *   <li>{@code attempt_count >= 3} → {@code FAILED} ({@code MAX_ATTEMPTS_EXCEEDED})</li>
 * </ol>
 */
@Component
public class PredictiveOutboxRecoverySweeper {

    public static final Duration EXPIRY_AGE = Duration.ofHours(24);
    public static final int DEFAULT_BATCH_SIZE = 50;

    private final PredictiveAlertOutboxRepository outboxRepository;
    private final PredictiveAlertRepository alertRepository;
    private final PredictiveAlertRuleEvaluator ruleEvaluator;
    private final PredictiveAlertRevisionProvider revisionProvider;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    @Autowired
    public PredictiveOutboxRecoverySweeper(
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRepository alertRepository,
            PredictiveAlertRuleEvaluator ruleEvaluator,
            Optional<PredictiveAlertRevisionProvider> revisionProvider,
            PlatformTransactionManager transactionManager) {
        this(outboxRepository, alertRepository, ruleEvaluator,
                revisionProvider.orElse(null), transactionManager, Clock.systemUTC());
    }

    public PredictiveOutboxRecoverySweeper(
            PredictiveAlertOutboxRepository outboxRepository,
            PredictiveAlertRepository alertRepository,
            PredictiveAlertRuleEvaluator ruleEvaluator,
            PredictiveAlertRevisionProvider revisionProvider,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.outboxRepository = outboxRepository;
        this.alertRepository = alertRepository;
        this.ruleEvaluator = ruleEvaluator;
        this.revisionProvider = revisionProvider;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public int sweepExpiredLeases() {
        return sweepExpiredLeases(DEFAULT_BATCH_SIZE);
    }

    public int sweepExpiredLeases(int batchSize) {
        Integer recovered = txTemplate.execute(status -> {
            Instant now = clock.instant();
            List<PredictiveAlertOutboxEntity> expiredLeases =
                    outboxRepository.findExpiredDeliveringLeasesForUpdate(now, batchSize);
            int processed = 0;

            for (PredictiveAlertOutboxEntity outbox : expiredLeases) {
                PredictiveAlertEntity alert = outbox.getAlert() != null
                        ? alertRepository.findByIdForUpdate(outbox.getAlert().getId()).orElse(null)
                        : null;

                outbox.setLeasedUntil(null);
                outbox.setUpdatedAt(now);

                // Step 1: 24-hour expiration check
                if (outbox.getCreatedAt().plus(EXPIRY_AGE).isBefore(now)) {
                    outbox.setStatus(PredictiveAlertStatus.EXPIRED);
                    if (alert != null) {
                        alert.setStatus(PredictiveAlertStatus.EXPIRED);
                    }
                // Step 2: Forecast revision superseding check (>= 3% shift or timing signal change)
                } else if (isSuperseded(alert)) {
                    outbox.setStatus(PredictiveAlertStatus.SUPERSEDED);
                    if (alert != null) {
                        alert.setStatus(PredictiveAlertStatus.SUPERSEDED);
                    }
                // Step 3: Retry if attempts < 3
                } else if (outbox.getAttemptCount() < PredictiveAlertOutboxEntity.MAX_ATTEMPTS) {
                    Duration backoff = PredictiveOutboxWorker.computeBackoff(outbox.getAttemptCount());
                    outbox.setStatus(PredictiveAlertStatus.PENDING);
                    outbox.setScheduledFor(now.plus(backoff));
                    if (alert != null) {
                        alert.setStatus(PredictiveAlertStatus.PENDING);
                    }
                // Step 4: Exhausted attempts -> terminal FAILED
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
                processed++;
            }
            return processed;
        });
        return recovered != null ? recovered : 0;
    }

    private boolean isSuperseded(PredictiveAlertEntity alert) {
        if (alert == null || revisionProvider == null || alert.getProduct() == null) {
            return false;
        }
        if (alert.getStatus() == PredictiveAlertStatus.SUPERSEDED) {
            return true;
        }
        Optional<PredictiveAlertRevisionProvider.ForecastRevisionSnapshot> latestOpt =
                revisionProvider.findLatestRevision(alert.getProduct().getId(), alert.getHorizonDays());
        if (latestOpt.isEmpty()) {
            return false;
        }
        PredictiveAlertRevisionProvider.ForecastRevisionSnapshot latest = latestOpt.get();
        return ruleEvaluator.shouldSupersede(
                alert.getPredictedPrice(),
                alert.getTimingSignal(),
                latest.predictedPrice(),
                latest.timingSignal()
        );
    }
}
