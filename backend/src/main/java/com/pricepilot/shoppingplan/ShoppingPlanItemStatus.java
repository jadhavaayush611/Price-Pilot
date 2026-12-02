package com.pricepilot.shoppingplan;

import java.util.EnumSet;
import java.util.Set;

/**
 * Canonical ADR-11 shopping plan item lifecycle statuses.
 * {@code REJECTED} is never silently equated to {@code REMOVED}.
 */
public enum ShoppingPlanItemStatus {
    PENDING_PRICE_DROP,
    BUY_NOW_RECOMMENDED,
    PURCHASED,
    REMOVED;

    public boolean canTransitionTo(ShoppingPlanItemStatus target) {
        if (target == null || target == this) {
            return false;
        }
        return allowedTargets().contains(target);
    }

    public Set<ShoppingPlanItemStatus> allowedTargets() {
        return switch (this) {
            case PENDING_PRICE_DROP -> EnumSet.of(BUY_NOW_RECOMMENDED, REMOVED);
            case BUY_NOW_RECOMMENDED -> EnumSet.of(PURCHASED, PENDING_PRICE_DROP, REMOVED);
            case PURCHASED, REMOVED -> EnumSet.noneOf(ShoppingPlanItemStatus.class);
        };
    }

    public boolean isTerminal() {
        return this == PURCHASED || this == REMOVED;
    }
}
