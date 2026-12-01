package com.pricepilot.collection;

/**
 * Summary counts for a single execution of {@link ScheduledPriceCollectionRunner}.
 */
public record CollectionRunResult(
        int accepted,
        int deduplicated,
        int rejected,
        int adapterFailures,
        boolean skippedBecauseDisabledOrRunning
) {
}
