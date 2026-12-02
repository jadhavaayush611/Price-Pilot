package com.pricepilot.simulation;

/**
 * Explicit release status for {@link SimulationResult#expectedSavings()} (WU-07 / ADR-08).
 * Kept distinct from {@link com.pricepilot.forecast.evaluation.CalibrationStatus} so Tier 1
 * empirical distribution-grounded savings are never mislabeled as Tier 2 {@code PROVISIONAL_PARAMETRIC}.
 */
public enum ExpectedSavingsStatus {
    /**
     * Tier 1 empirical residual distribution passed Claim A coverage, non-shift, and Claim B gates.
     */
    VALIDATED_EMPIRICAL,
    /**
     * Tier 1 empirical residual distribution passed Claim A coverage and non-shift gates,
     * while Claim B binary drop-probability calibration failed (dropProbability remains suppressed).
     */
    EMPIRICAL_UNVALIDATED_PROBABILITY,
    /**
     * Expected savings suppressed due to Tier 2/Tier 3 sample size, Claim A failure,
     * distribution shift, or missing/invalid price inputs.
     */
    SUPPRESSED
}
