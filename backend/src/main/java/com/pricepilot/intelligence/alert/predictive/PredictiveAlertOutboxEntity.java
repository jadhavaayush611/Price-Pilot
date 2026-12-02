package com.pricepilot.intelligence.alert.predictive;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * JPA entity for {@code predictive_alert_outbox} (V1.25 / ADR-10).
 * Guarantees durable at-least-once in-app delivery with bounded 3-attempt retries and 5-minute leases.
 */
@Entity
@Table(name = "predictive_alert_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PredictiveAlertOutboxEntity {

    public static final String CHANNEL_IN_APP = "in_app";
    public static final int MAX_ATTEMPTS = 3;
    public static final String FAILURE_MAX_ATTEMPTS = "MAX_ATTEMPTS_EXCEEDED";
    public static final String FAILURE_TERMINAL_ERROR = "TERMINAL_ERROR";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "alert_id", nullable = false)
    private PredictiveAlertEntity alert;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "channel", nullable = false, length = 32)
    @Builder.Default
    private String channel = CHANNEL_IN_APP;

    @Column(name = "forecast_cycle_id", nullable = false, length = 64)
    private String forecastCycleId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 160)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    @Builder.Default
    private PredictiveAlertStatus status = PredictiveAlertStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    @Builder.Default
    private int attemptCount = 0;

    @Column(name = "scheduled_for")
    private Instant scheduledFor;

    @Column(name = "leased_until")
    private Instant leasedUntil;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "failure_reason", length = 64)
    private String failureReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_json", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> payloadJson;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    public static String buildIdempotencyKey(UUID alertId, String forecastCycleId, String channel) {
        return "idem_alert_" + alertId + "_" + forecastCycleId + "_" + channel;
    }
}
