package com.pricepilot.shoppingplan;

/**
 * Thrown on invalid shopping plan lifecycle transitions, duplicate plan items,
 * or recalculation on terminal/completed plans (mapped to HTTP 409 Conflict).
 */
public class ShoppingPlanConflictException extends RuntimeException {

    public ShoppingPlanConflictException(String message) {
        super(message);
    }
}
