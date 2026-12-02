package com.pricepilot.shoppingplan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ShoppingPlanResponseDTO(
        UUID id,
        UUID userId,
        String name,
        String description,
        ShoppingPlanStatus status,
        BigDecimal budgetLimit,
        String currency,
        BigDecimal totalEstimatedCost,
        BigDecimal totalExpectedSavings,
        Instant lastRecalculatedAt,
        List<ShoppingPlanItemResponseDTO> items,
        Instant createdAt,
        Instant updatedAt
) {
    public static ShoppingPlanResponseDTO fromEntity(ShoppingPlanEntity plan, List<ShoppingPlanItemEntity> items) {
        if (plan == null) {
            return null;
        }
        List<ShoppingPlanItemResponseDTO> itemDtos = items == null
                ? List.of()
                : items.stream().map(ShoppingPlanItemResponseDTO::fromEntity).toList();
        return new ShoppingPlanResponseDTO(
                plan.getId(),
                plan.getUser() != null ? plan.getUser().getId() : null,
                plan.getName(),
                plan.getDescription(),
                plan.getStatus(),
                plan.getBudgetLimit(),
                plan.getCurrency(),
                plan.getTotalEstimatedCost(),
                plan.getTotalExpectedSavings(),
                plan.getLastRecalculatedAt(),
                itemDtos,
                plan.getCreatedAt(),
                plan.getUpdatedAt()
        );
    }
}
