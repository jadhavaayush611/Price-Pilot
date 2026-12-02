package com.pricepilot.shoppingplan;

import java.util.EnumSet;
import java.util.Set;

/**
 * Canonical ADR-11 shopping plan lifecycle statuses.
 * {@code CANCELLED} is never silently equated to {@code ARCHIVED}.
 */
public enum ShoppingPlanStatus {
    DRAFT,
    ACTIVE,
    PAUSED,
    COMPLETED,
    ARCHIVED;

    public boolean canTransitionTo(ShoppingPlanStatus target) {
        if (target == null || target == this) {
            return false;
        }
        return allowedTargets().contains(target);
    }

    public Set<ShoppingPlanStatus> allowedTargets() {
        return switch (this) {
            case DRAFT -> EnumSet.of(ACTIVE, ARCHIVED);
            case ACTIVE -> EnumSet.of(PAUSED, COMPLETED, ARCHIVED);
            case PAUSED -> EnumSet.of(ACTIVE, ARCHIVED);
            case COMPLETED -> EnumSet.of(ARCHIVED);
            case ARCHIVED -> EnumSet.noneOf(ShoppingPlanStatus.class);
        };
    }

    public boolean isTerminal() {
        return this == ARCHIVED;
    }

    public boolean allowsRecalculation() {
        return this == DRAFT || this == ACTIVE || this == PAUSED;
    }
}
