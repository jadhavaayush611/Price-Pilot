package com.pricepilot.forecast.evaluation;

import java.util.List;

/**
 * Evaluates the authoritative ADR-05 5-Criteria Release Gate for Claim B (drop probabilities).
 * <p>
 * Five equal-width bins: [0.0, 0.2), [0.2, 0.4), [0.4, 0.6), [0.6, 0.8), [0.8, 1.0].
 * Empty bins contribute 0 to ECE; sparse non-empty bins (0 < |B_b| < 5) DO contribute to ECE;
 * at least 3 of 5 bins must have |B_b| >= 5 for Criterion 3 eligibility.
 */
public final class BrierEceGateEvaluator {

    public static final int MIN_EVAL_SAMPLES = 30;
    public static final int NUM_BINS = 5;
    public static final int MIN_BIN_POPULATION = 5;
    public static final int MIN_POPULATED_BINS = 3;
    public static final double MAX_ECE = 0.10;

    public record GateEvaluationResult(
            CalibrationStatus status,
            boolean released,
            int evalSampleCount,
            double baseRateYBar,
            double brierScore,
            double brierClimatology,
            double brierSkillScore,
            double expectedCalibrationError,
            int[] binCounts,
            boolean criterion1SampleSizePassed,
            boolean criterion2VariancePassed,
            boolean criterion3BinPopulationPassed,
            boolean criterion4PositiveSkillPassed,
            boolean criterion5EcePassed,
            String failureReason
    ) {
    }

    private BrierEceGateEvaluator() {
    }

    public static GateEvaluationResult evaluate(List<Double> predictedProbabilities, List<Integer> realizedOutcomes) {
        if (predictedProbabilities == null || realizedOutcomes == null
                || predictedProbabilities.size() != realizedOutcomes.size()) {
            throw new IllegalArgumentException("Probabilities and outcomes must be non-null and equal length");
        }
        int m = predictedProbabilities.size();
        boolean c1 = m >= MIN_EVAL_SAMPLES;

        int[] binCounts = new int[NUM_BINS];
        double[] binProbSum = new double[NUM_BINS];
        double[] binOutcomeSum = new double[NUM_BINS];

        double totalOutcomeSum = 0.0;
        double sse = 0.0;

        for (int i = 0; i < m; i++) {
            double p = predictedProbabilities.get(i);
            int y = realizedOutcomes.get(i);
            if (!Double.isFinite(p) || p < 0.0 || p > 1.0) {
                throw new IllegalArgumentException("Probability out of [0, 1] at index " + i + ": " + p);
            }
            if (y != 0 && y != 1) {
                throw new IllegalArgumentException("Outcome must be 0 or 1 at index " + i + ": " + y);
            }

            int bin = resolveBinIndex(p);
            binCounts[bin]++;
            binProbSum[bin] += p;
            binOutcomeSum[bin] += y;
            totalOutcomeSum += y;

            double err = p - y;
            sse += err * err;
        }

        double yBar = m > 0 ? totalOutcomeSum / m : 0.0;
        double bs = m > 0 ? sse / m : 0.0;
        double bsClimatology = yBar * (1.0 - yBar);

        boolean c2 = m > 0 && yBar > 0.0 && yBar < 1.0 && bsClimatology > 0.0;

        int populatedBins = 0;
        double ece = 0.0;
        for (int b = 0; b < NUM_BINS; b++) {
            int count = binCounts[b];
            if (count >= MIN_BIN_POPULATION) {
                populatedBins++;
            }
            if (count > 0 && m > 0) {
                double pBarB = binProbSum[b] / count;
                double yBarB = binOutcomeSum[b] / count;
                ece += ((double) count / m) * Math.abs(pBarB - yBarB);
            }
        }
        boolean c3 = populatedBins >= MIN_POPULATED_BINS;

        double bss = c2 ? 1.0 - (bs / bsClimatology) : Double.NaN;
        boolean c4 = c2 && Double.isFinite(bss) && bss > 0.0;
        boolean c5 = m > 0 && ece <= MAX_ECE;

        CalibrationStatus status;
        String failureReason = null;
        if (!c1) {
            status = CalibrationStatus.UNCALIBRATED_SAMPLE_SIZE;
            failureReason = "M_eval=" + m + " < " + MIN_EVAL_SAMPLES;
        } else if (!c2) {
            status = CalibrationStatus.UNCALIBRATED_ZERO_VARIANCE;
            failureReason = "Zero climatology variance (y_bar=" + yBar + ")";
        } else if (!c3) {
            status = CalibrationStatus.UNCALIBRATED_SPARSE_BINS;
            failureReason = "Populated bins (>=5) = " + populatedBins + " < " + MIN_POPULATED_BINS;
        } else if (!c4) {
            status = CalibrationStatus.UNCALIBRATED_METRIC_FAILURE;
            failureReason = "BSS=" + bss + " <= 0";
        } else if (!c5) {
            status = CalibrationStatus.UNCALIBRATED_METRIC_FAILURE;
            failureReason = "ECE=" + ece + " > " + MAX_ECE;
        } else {
            status = CalibrationStatus.CALIBRATED;
        }

        boolean released = c1 && c2 && c3 && c4 && c5;
        return new GateEvaluationResult(
                status, released, m, yBar, bs, bsClimatology, bss, ece,
                binCounts, c1, c2, c3, c4, c5, failureReason
        );
    }

    /**
     * Computes non-parametric ECDF drop probability {@code P(e < originPrice - predictedPrice)}.
     */
    public static double computeEcdfDropProbability(double[] calibrationResiduals, double threshold) {
        if (calibrationResiduals == null || calibrationResiduals.length == 0) {
            throw new IllegalArgumentException("calibrationResiduals must not be empty");
        }
        int below = 0;
        for (double e : calibrationResiduals) {
            if (e < threshold) {
                below++;
            }
        }
        return (double) below / calibrationResiduals.length;
    }

    public static int resolveBinIndex(double p) {
        if (p >= 0.8) {
            return 4; // [0.8, 1.0] inclusive of 1.0
        }
        int idx = (int) Math.floor(p / 0.2);
        return Math.max(0, Math.min(4, idx));
    }
}
