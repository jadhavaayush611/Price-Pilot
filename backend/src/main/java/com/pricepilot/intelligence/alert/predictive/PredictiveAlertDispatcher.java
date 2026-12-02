package com.pricepilot.intelligence.alert.predictive;

import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Delivery SPI for {@link PredictiveOutboxWorker}.
 * Default implementation dispatches via the in-app notification model (durable DB availability).
 * Classifies HTTP status codes and timeouts per ADR-10.
 */
public interface PredictiveAlertDispatcher {

    Set<Integer> RETRYABLE_HTTP_STATUSES = Set.of(429, 500, 502, 503, 504);
    Set<Integer> TERMINAL_HTTP_STATUSES = Set.of(400, 401, 403, 404, 422);

    record DispatchResult(boolean success, Integer httpStatus, boolean retryable, boolean terminal, String reason) {
        public static DispatchResult delivered() {
            return new DispatchResult(true, 200, false, false, null);
        }

        public static DispatchResult fromHttpStatus(int status, String reason) {
            if (status >= 200 && status < 300) {
                return new DispatchResult(true, status, false, false, null);
            }
            if (TERMINAL_HTTP_STATUSES.contains(status)) {
                return new DispatchResult(false, status, false, true, reason != null ? reason : "HTTP_" + status);
            }
            if (RETRYABLE_HTTP_STATUSES.contains(status)) {
                return new DispatchResult(false, status, true, false, reason != null ? reason : "HTTP_" + status);
            }
            return new DispatchResult(false, status, true, false, reason != null ? reason : "HTTP_" + status);
        }

        public static DispatchResult timeout(String reason) {
            return new DispatchResult(false, null, true, false, reason != null ? reason : "TIMEOUT");
        }
    }

    DispatchResult dispatch(PredictiveAlertOutboxEntity outbox, String idempotencyKey);

    @Component
    class InAppPredictiveAlertDispatcher implements PredictiveAlertDispatcher {
        @Override
        public DispatchResult dispatch(PredictiveAlertOutboxEntity outbox, String idempotencyKey) {
            if (outbox == null || outbox.getAlert() == null || idempotencyKey == null || idempotencyKey.isBlank()) {
                return DispatchResult.fromHttpStatus(400, "INVALID_OUTBOX_PAYLOAD");
            }
            // In-app notification is durably persisted in predictive_alerts and exposed via authenticated API.
            return DispatchResult.delivered();
        }
    }
}
