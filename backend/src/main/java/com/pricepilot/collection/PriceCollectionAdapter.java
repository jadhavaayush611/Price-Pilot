package com.pricepilot.collection;

import java.util.List;

/**
 * Service Provider Interface (SPI) for bounded price observation collection adapters.
 * Implementing this interface does not imply commercial authorization; adapters must
 * enforce authorization and health checks via {@link #isAuthorizedAndHealthy()}.
 */
public interface PriceCollectionAdapter {

    /**
     * Canonical provider identifier persisted in {@code price_observations.provider_id}.
     */
    String getProviderId();

    /**
     * Verifies whether this adapter is explicitly authorized and healthy to execute in the current environment.
     */
    boolean isAuthorizedAndHealthy();

    /**
     * Fetches bounded raw observations for the given context.
     */
    List<CollectedPriceObservation> fetchLatestObservations(CollectionQueryContext context);
}
