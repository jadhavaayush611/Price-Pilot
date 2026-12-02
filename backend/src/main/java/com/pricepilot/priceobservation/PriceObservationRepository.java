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
     * Diagnostic-only query retrieving all observations (including SIMULATED and UNVERIFIED)
     * for a product ordered by observation timestamp descending.
     * <p>
     * <strong>ADR-17 Restriction:</strong> MUST NOT be used for analytical forecasting,
     * training, calibration, observation count N, or residual count M_h.
     *
     * @param productId product UUID.
     * @return list of all observations for diagnostic inspection.
     */
    List<PriceObservationEntity> findByProductIdOrderByObservedAtDesc(UUID productId);

    /**
     * Counts eligible genuine observations for a product per ADR-17.
     * Simulated and unverified records contribute 0.
     *
     * @param productId product UUID.
     * @return eligible observation count N.
     */
    @Query("SELECT COUNT(o) FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED'")
    long countEligibleObservationsForProduct(@Param("productId") UUID productId);

    /**
     * Retrieves eligible genuine observations for baseline comparison (excluding SIMULATED, requiring VERIFIED),
     * matching the exact seller (or NULL seller when sellerId is null), ordered newest-first.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND ((:sellerId IS NULL AND o.seller IS NULL) OR (:sellerId IS NOT NULL AND o.seller.id = :sellerId)) " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt DESC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleBaselinesForProductAndSeller(
            @Param("productId") UUID productId,
            @Param("sellerId") UUID sellerId);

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

    /**
     * Retrieves all eligible genuine observations for a specific product and seller per ADR-17.
     * Strictly excludes simulated records, requires VERIFIED status, and filters to the exact sellerId.
     * Resolves multiple same-second observations deterministically using:
     * ORDER BY observedAt ASC, createdAt DESC, id DESC
     *
     * @param productId product UUID.
     * @param sellerId  seller UUID.
     * @return chronologically ordered list of eligible genuine observations for that seller.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND o.seller.id = :sellerId " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt ASC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleObservationsForProductAndSeller(
            @Param("productId") UUID productId,
            @Param("sellerId") UUID sellerId);

    /**
     * Retrieves ADR-17 eligible observations for a product up to {@code asOf} (inclusive)
     * for leakage-safe historical walk-forward evaluation.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND o.observedAt <= :asOf " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt ASC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleObservationsForProductAsOf(
            @Param("productId") UUID productId,
            @Param("asOf") java.time.Instant asOf);

    /**
     * Retrieves ADR-17 eligible observations for a product and seller up to {@code asOf} (inclusive)
     * for leakage-safe historical walk-forward evaluation.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE o.product.id = :productId " +
            "  AND o.seller.id = :sellerId " +
            "  AND o.observedAt <= :asOf " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt ASC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleObservationsForProductAndSellerAsOf(
            @Param("productId") UUID productId,
            @Param("sellerId") UUID sellerId,
            @Param("asOf") java.time.Instant asOf);

    /**
     * Retrieves ADR-17 eligible observations for a canonical product category and authoritative
     * market region up to {@code asOf} for empirical seasonality estimation (WU-06 / V1.27).
     * Observations with NULL/unknown {@code marketRegion} are strictly excluded.
     */
    @Query("SELECT o FROM PriceObservationEntity o " +
            "WHERE LOWER(TRIM(o.product.category)) = LOWER(TRIM(:category)) " +
            "  AND o.marketRegion = :marketRegion " +
            "  AND o.observedAt <= :asOf " +
            "  AND o.provenanceType != 'SIMULATED' " +
            "  AND o.verificationStatus = 'VERIFIED' " +
            "ORDER BY o.observedAt ASC, o.createdAt DESC, o.id DESC")
    List<PriceObservationEntity> findEligibleObservationsForCategoryAndRegionAsOf(
            @Param("category") String category,
            @Param("marketRegion") String marketRegion,
            @Param("asOf") java.time.Instant asOf);
}
