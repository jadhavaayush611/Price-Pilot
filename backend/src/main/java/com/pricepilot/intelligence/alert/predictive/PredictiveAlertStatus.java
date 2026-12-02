package com.pricepilot.intelligence.alert.predictive;

/**
 * Canonical 6-state lifecycle for predictive alerts and transactional outbox records (WU-08 / ADR-10).
 */
public enum PredictiveAlertStatus {
    PENDING,
    DELIVERING,
    DELIVERED,
    SUPERSEDED,
    EXPIRED,
    FAILED
}
