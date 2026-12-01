package com.pricepilot.forecast.evaluation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PriceForecastEvaluationRepository extends JpaRepository<PriceForecastEvaluationEntity, UUID> {

    List<PriceForecastEvaluationEntity> findByProductIdAndHorizonDaysOrderByCreatedAtDesc(UUID productId, Integer horizonDays);
}
