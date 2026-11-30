package com.pricepilot.priceobservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA Repository for managing {@link PriceObservationEntity}.
 * Implements deterministic query ordering and ADR-17 isolation.
 */
@Repository
public interface PriceObservationRepository extends JpaRepository<PriceObservationEntity, UUID> {

    /**
     * Finds an observation by its unique idempotency hash.
     *
     * @param idempotencyKey canonical 64-character lowercase SHA-256 hex string.
     * @return the observation entity if found.
     */
    Optional<PriceObservationEntity> findByIdempotencyKey(String idempotencyKey);

    /**
     * Checks if an observation already exists with the given idempotency key.
     *
     * @param idempotencyKey canonical idempotency key.
     * @return true if an observation with this key exists.
     */
    boolean existsByIdempotencyKey(String idempotencyKey);

    /**
     * Retrieves all observations for a product ordered by observation timestamp descending.
     *
     * @param productId product UUID.
     * @return list of observations.
     */
    List<PriceObservationEntity> findByProductIdOrderByObservedAtDesc(UUID productId);

    /**
     * Retrieves all eligible genuine observations for production forecasting per ADR-17.
     * Strictly filters out simulated records and requires verified status.
     * Resolves multiple same-second observations deterministically using:
     * ORDER BY observedAt ASC, createdAt DESC, id DESC
     *
     * @param productId product UUID.
     * @return list of eligible genuine observations.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt ASC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleObservationsForProduct(@Param("productId") UUID productId);
}
