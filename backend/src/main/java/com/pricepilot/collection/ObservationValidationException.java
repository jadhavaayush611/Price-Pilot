package com.pricepilot.collection;

/**
 * Thrown when a raw collected observation fails normalization, currency verification,
 * timestamp validation, or anomaly-rejection checks at the ingestion boundary.
 */
public class ObservationValidationException extends RuntimeException {

    public ObservationValidationException(String message) {
        super(message);
    }
}
