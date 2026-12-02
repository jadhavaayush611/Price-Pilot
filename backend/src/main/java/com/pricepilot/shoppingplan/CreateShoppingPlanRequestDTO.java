package com.pricepilot.shoppingplan;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateShoppingPlanRequestDTO(
        @NotBlank(message = "Plan name is required")
        @Size(max = 160, message = "Plan name must not exceed 160 characters")
        String name,

        @Size(max = 2000, message = "Description must not exceed 2000 characters")
        String description,

        @DecimalMin(value = "0.01", message = "budgetLimit must be positive")
        BigDecimal budgetLimit
) {
}
