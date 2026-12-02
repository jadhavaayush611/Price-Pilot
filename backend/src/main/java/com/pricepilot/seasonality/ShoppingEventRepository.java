package com.pricepilot.seasonality;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ShoppingEventRepository extends JpaRepository<ShoppingEventEntity, UUID> {

    Optional<ShoppingEventEntity> findByEventKey(String eventKey);

    @Query("SELECT e FROM ShoppingEventEntity e " +
            "WHERE e.region IN :regions " +
            "  AND e.endTimeUtc >= :windowStart " +
            "  AND e.startTimeUtc <= :windowEnd " +
            "ORDER BY e.startTimeUtc ASC, e.eventKey ASC")
    List<ShoppingEventEntity> findByRegionsAndOverlappingWindow(
            @Param("regions") List<MarketRegion> regions,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd);

    @Query("SELECT e FROM ShoppingEventEntity e " +
            "WHERE e.region = :region " +
            "  AND e.endTimeUtc <= :asOf " +
            "ORDER BY e.startTimeUtc ASC, e.eventKey ASC")
    List<ShoppingEventEntity> findCompletedHistoricalEventsByRegion(
            @Param("region") MarketRegion region,
            @Param("asOf") Instant asOf);
}
