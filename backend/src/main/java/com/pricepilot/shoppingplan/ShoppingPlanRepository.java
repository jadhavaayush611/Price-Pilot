package com.pricepilot.shoppingplan;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ShoppingPlanRepository extends JpaRepository<ShoppingPlanEntity, UUID> {

    @Query("SELECT sp FROM ShoppingPlanEntity sp WHERE sp.user.id = :userId ORDER BY sp.updatedAt DESC")
    Page<ShoppingPlanEntity> findAllByUserIdOrderByUpdatedAtDesc(@Param("userId") UUID userId, Pageable pageable);

    @Query("SELECT sp FROM ShoppingPlanEntity sp WHERE sp.id = :id AND sp.user.id = :userId")
    Optional<ShoppingPlanEntity> findByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT sp FROM ShoppingPlanEntity sp WHERE sp.id = :id AND sp.user.id = :userId")
    Optional<ShoppingPlanEntity> findByIdAndUserIdForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);
}
