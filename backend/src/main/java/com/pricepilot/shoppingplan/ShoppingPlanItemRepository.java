package com.pricepilot.shoppingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ShoppingPlanItemRepository extends JpaRepository<ShoppingPlanItemEntity, UUID> {

    @Query("SELECT i FROM ShoppingPlanItemEntity i " +
           "JOIN FETCH i.product p " +
           "WHERE i.plan.id = :planId " +
           "ORDER BY i.createdAt ASC")
    List<ShoppingPlanItemEntity> findAllByPlanIdWithProduct(@Param("planId") UUID planId);

    @Query("SELECT i FROM ShoppingPlanItemEntity i " +
           "JOIN FETCH i.product p " +
           "WHERE i.id = :itemId AND i.plan.id = :planId AND i.plan.user.id = :userId")
    Optional<ShoppingPlanItemEntity> findByIdAndPlanIdAndUserId(
            @Param("itemId") UUID itemId,
            @Param("planId") UUID planId,
            @Param("userId") UUID userId);

    boolean existsByPlanIdAndProductId(UUID planId, UUID productId);
}
