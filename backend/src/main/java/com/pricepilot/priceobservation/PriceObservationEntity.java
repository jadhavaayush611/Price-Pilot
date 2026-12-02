package com.pricepilot.priceobservation;

import com.pricepilot.product.ProductEntity;
import com.pricepilot.seller.SellerEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * JPA Entity representing a discrete point-in-time price observation.
 * Specifications:
 * - ADR-01: Canonical Price Observation Storage Model (Flyway V1.21)
 * - ADR-02: Dual-Currency Representation & Conversion Auditability
 * - ADR-03: Orthogonal Provenance, Verification, and Freshness Taxonomy
 * - ADR-17: Simulated Data Backend Isolation Policy
 */
@Entity
@Table(name = "price_observations", indexes = {
        @Index(name = "idx_price_observations_product_observed", columnList = "product_id, observed_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PriceObservationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private ProductEntity product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id")
    private SellerEntity seller;

    @Column(name = "provider_id", nullable = false, length = 50)
    private String providerId;

    @Column(name = "source_identifier", nullable = false, length = 100)
    private String sourceIdentifier;

    @Column(name = "raw_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal rawPrice;

    @Column(name = "raw_currency", nullable = false, length = 3)
    private String rawCurrency;

    @Column(name = "canonical_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal canonicalPrice;

    @Column(name = "canonical_currency", nullable = false, length = 3)
    @Builder.Default
    private String canonicalCurrency = "USD";

    @Column(name = "exchange_rate", nullable = false, precision = 12, scale = 6)
    private BigDecimal exchangeRate;

    @Column(name = "exchange_rate_source", nullable = false, length = 50)
    private String exchangeRateSource;

    @Column(name = "exchange_rate_timestamp", nullable = false)
    private Instant exchangeRateTimestamp;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(name = "provenance_type", nullable = false, length = 30)
    private String provenanceType;

    @Column(name = "verification_status", nullable = false, length = 30)
    private String verificationStatus;

    /**
     * Authoritative market-region attribution (V1.27): 'US', 'IN', 'GLOBAL', or NULL (unknown/legacy).
     * Never inferred from currency, seller name, or user preferences.
     */
    @Column(name = "market_region", length = 16)
    private String marketRegion;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 64)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    @PreUpdate
    public void prePersist() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        // Enforce strict canonical USD invariant (ADR-02)
        if (this.canonicalCurrency == null || this.canonicalCurrency.isBlank()) {
            this.canonicalCurrency = "USD";
        } else if (!"USD".equals(this.canonicalCurrency)) {
            throw new IllegalArgumentException("canonicalCurrency must be strictly 'USD' per ADR-02 invariant, but was: " + this.canonicalCurrency);
        }

        // Enforce authoritative marketRegion invariant (V1.27): NULL or US/IN/GLOBAL only
        if (this.marketRegion != null) {
            if (!"US".equals(this.marketRegion)
                    && !"IN".equals(this.marketRegion)
                    && !"GLOBAL".equals(this.marketRegion)) {
                throw new IllegalArgumentException("marketRegion must be NULL, 'US', 'IN', or 'GLOBAL', but was: " + this.marketRegion);
            }
        }

        // Enforce strict second-level UTC precision on timestamps (ADR-01)
        if (this.observedAt != null) {
            this.observedAt = this.observedAt.truncatedTo(ChronoUnit.SECONDS);
            if (this.observedAt.isAfter(Instant.now())) {
                throw new IllegalArgumentException("Price observation observedAt cannot be in the future (ADR-01/ADR-03): " + this.observedAt);
            }
        }
        if (this.exchangeRateTimestamp != null) {
            this.exchangeRateTimestamp = this.exchangeRateTimestamp.truncatedTo(ChronoUnit.SECONDS);
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        } else {
            this.createdAt = this.createdAt.truncatedTo(ChronoUnit.SECONDS);
        }
    }

    /**
     * Dynamically derives freshness status based on observation age as of now per ADR-03.
     * Observations aged <= 168 hours (7 days) evaluate to FRESH; older observations evaluate to STALE.
     *
     * @return "FRESH" if <= 168 hours old, "STALE" otherwise.
     */
    @Transient
    public String getFreshnessClassification() {
        return getFreshnessClassificationAt(Instant.now());
    }

    /**
     * Dynamically derives freshness status as of an arbitrary reference instant per ADR-03.
     * Demonstrates dynamic transition from FRESH to STALE as time elapses without mutating the entity.
     *
     * @param asOf reference evaluation instant.
     * @return "FRESH" if <= 168 hours old relative to asOf, "STALE" otherwise.
     */
    @Transient
    public String getFreshnessClassificationAt(Instant asOf) {
        if (this.observedAt == null || asOf == null) {
            return "STALE";
        }
        long ageHours = Duration.between(this.observedAt, asOf).abs().toHours();
        return ageHours <= 168 ? "FRESH" : "STALE";
    }

    /**
     * Checks whether this observation is eligible for production analytical forecasting
     * per ADR-17 (simulated data backend isolation).
     *
     * @return true if verified genuine observation, false if simulated or unverified.
     */
    @Transient
    public boolean isEligibleForProductionAnalytics() {
        return !"SIMULATED".equalsIgnoreCase(this.provenanceType)
                && "VERIFIED".equalsIgnoreCase(this.verificationStatus);
    }
}
