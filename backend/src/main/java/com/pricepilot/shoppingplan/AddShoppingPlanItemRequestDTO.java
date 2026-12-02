package com.pricepilot.shoppingplan;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record AddShoppingPlanItemRequestDTO(
        @NotNull(message = "productId is required")
        UUID productId,

        @Min(value = 1, message = "quantity must be at least 1")
        Integer quantity,

        @DecimalMin(value = "0.01", message = "targetPrice must be positive")
        BigDecimal targetPrice
) {
}
