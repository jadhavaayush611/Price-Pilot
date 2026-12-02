package com.pricepilot.intelligence.alert.predictive;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PredictiveAlertRepository extends JpaRepository<PredictiveAlertEntity, UUID> {

    @Query("SELECT pa FROM PredictiveAlertEntity pa " +
           "JOIN FETCH pa.product p " +
           "WHERE pa.user.id = :userId " +
           "  AND pa.status = com.pricepilot.intelligence.alert.predictive.PredictiveAlertStatus.DELIVERED " +
           "ORDER BY pa.createdAt DESC")
    Page<PredictiveAlertEntity> findAllByUserIdOrderByCreatedAtDesc(@Param("userId") UUID userId, Pageable pageable);

    @Query("SELECT pa FROM PredictiveAlertEntity pa " +
           "JOIN FETCH pa.product p " +
           "WHERE pa.id = :id AND pa.user.id = :userId " +
           "  AND pa.status = com.pricepilot.intelligence.alert.predictive.PredictiveAlertStatus.DELIVERED")
    Optional<PredictiveAlertEntity> findByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    Optional<PredictiveAlertEntity> findByUserIdAndProductIdAndHorizonDaysAndForecastCycleId(
            UUID userId, UUID productId, Integer horizonDays, String forecastCycleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pa FROM PredictiveAlertEntity pa WHERE pa.id = :id")
    Optional<PredictiveAlertEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT pa FROM PredictiveAlertEntity pa " +
           "WHERE pa.product.id = :productId " +
           "  AND pa.horizonDays = :horizonDays " +
           "  AND pa.status IN ('PENDING', 'DELIVERING')")
    List<PredictiveAlertEntity> findActivePendingOrDeliveringByProductAndHorizon(
            @Param("productId") UUID productId,
            @Param("horizonDays") Integer horizonDays);
}
