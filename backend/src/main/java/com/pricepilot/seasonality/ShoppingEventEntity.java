package com.pricepilot.seasonality;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * JPA entity representing a factual shopping event calendar entry (V1.24 / ADR-07).
 * Distinct from price observations; provenance is strictly {@code CURATED_STATIC}.
 */
@Entity
@Table(name = "shopping_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShoppingEventEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "event_key", nullable = false, unique = true, length = 128)
    private String eventKey;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32)
    private ShoppingEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "region", nullable = false, length = 16)
    private MarketRegion region;

    @Column(name = "occurrence_year", nullable = false)
    private Integer occurrenceYear;

    @Column(name = "start_time_utc", nullable = false)
    private Instant startTimeUtc;

    @Column(name = "end_time_utc", nullable = false)
    private Instant endTimeUtc;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_categories", columnDefinition = "jsonb", nullable = false)
    @Builder.Default
    private List<String> targetCategories = new ArrayList<>();

    @Column(name = "provenance_type", nullable = false, length = 32)
    @Builder.Default
    private String provenanceType = "CURATED_STATIC";

    @Column(name = "verification_status", nullable = false, length = 32)
    @Builder.Default
    private String verificationStatus = "VERIFIED";

    @Column(name = "source_identifier", nullable = false, length = 128)
    private String sourceIdentifier;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void validateAndTimestamp() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (startTimeUtc == null || endTimeUtc == null || !endTimeUtc.isAfter(startTimeUtc)) {
            throw new IllegalArgumentException("endTimeUtc must be strictly after startTimeUtc");
        }
        if (timezone == null || timezone.isBlank()) {
            throw new IllegalArgumentException("timezone must not be blank");
        }
        try {
            timezone = java.time.ZoneId.of(timezone.trim()).getId();
        } catch (java.time.DateTimeException ex) {
            throw new IllegalArgumentException("Invalid IANA timezone: '" + timezone + "'", ex);
        }
        if (targetCategories == null || targetCategories.isEmpty()) {
            throw new IllegalArgumentException("targetCategories must not be empty");
        }
        if (provenanceType == null || !"CURATED_STATIC".equals(provenanceType)) {
            throw new IllegalArgumentException("ShoppingEventEntity provenanceType must be CURATED_STATIC");
        }
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }
}
