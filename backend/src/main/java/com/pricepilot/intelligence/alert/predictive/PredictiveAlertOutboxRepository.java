package com.pricepilot.intelligence.alert.predictive;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PredictiveAlertOutboxRepository extends JpaRepository<PredictiveAlertOutboxEntity, UUID> {

    Optional<PredictiveAlertOutboxEntity> findByAlertId(UUID alertId);

    Optional<PredictiveAlertOutboxEntity> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PredictiveAlertOutboxEntity o WHERE o.id = :id")
    Optional<PredictiveAlertOutboxEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Atomic PostgreSQL worker claim (ADR-10):
     * Claims ONLY due PENDING rows ({@code scheduled_for IS NULL OR scheduled_for <= :now})
     * using {@code LIMIT 1 FOR UPDATE SKIP LOCKED}, increments {@code attempt_count},
     * transitions to {@code DELIVERING}, and sets a 5-minute lease ({@code :leasedUntil}).
     */
    @Query(value = """
            UPDATE predictive_alert_outbox
            SET status = 'DELIVERING',
                leased_until = :leasedUntil,
                attempt_count = attempt_count + 1,
                updated_at = :now
            WHERE id = (
                SELECT id FROM predictive_alert_outbox
                WHERE status = 'PENDING'
                  AND (scheduled_for IS NULL OR scheduled_for <= :now)
                ORDER BY created_at ASC
                LIMIT 1
                FOR UPDATE SKIP LOCKED
            )
            RETURNING *
            """, nativeQuery = true)
    Optional<PredictiveAlertOutboxEntity> claimNextDuePending(
            @Param("now") Instant now,
            @Param("leasedUntil") Instant leasedUntil);

    /**
     * Finds expired DELIVERING leases exclusively for the recovery sweeper (ADR-10).
     */
    @Query(value = """
            SELECT * FROM predictive_alert_outbox
            WHERE status = 'DELIVERING'
              AND leased_until IS NOT NULL
              AND leased_until < :now
            ORDER BY leased_until ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<PredictiveAlertOutboxEntity> findExpiredDeliveringLeasesForUpdate(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize);
}
