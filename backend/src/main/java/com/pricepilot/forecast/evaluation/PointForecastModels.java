package com.pricepilot.forecast.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure deterministic implementations of Naive Drift, Simple Exponential Smoothing (SES),
 * and Holt's Linear Trend, plus training-only parameter fitting and benchmark comparison.
 * <p>
 * Monetary outputs are returned as {@link BigDecimal} at scale 2 ({@link RoundingMode#HALF_UP}).
 * Internal recursive smoothing uses validated finite IEEE-754 doubles with explicit checks
 * rejecting negative or non-finite intermediate values.
 */
public final class PointForecastModels {

    public static final int MIN_BENCHMARK_TEST_POINTS = 5;
    private static final double[] SES_ALPHA_GRID = {0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9};
    private static final double[] HOLT_PARAM_GRID = {0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9};

    private PointForecastModels() {
    }

    public static FittedForecastModel fitSes(List<DailyPricePoint> trainSeries) {
        if (trainSeries == null || trainSeries.size() < 2) {
            return new FittedForecastModel(ForecastModelType.SES, 0.0, 0.0, false, "INSUFFICIENT_TRAINING_SERIES");
        }
        double[] y = toValidatedDoubles(trainSeries);
        if (y == null) {
            return new FittedForecastModel(ForecastModelType.SES, 0.0, 0.0, false, "INVALID_TRAINING_VALUES");
        }

        double bestAlpha = 0.3;
        double bestMae = Double.POSITIVE_INFINITY;
        for (double alpha : SES_ALPHA_GRID) {
            double mae = computeSesTrainingMae(y, alpha);
            if (Double.isFinite(mae) && mae < bestMae) {
                bestMae = mae;
                bestAlpha = alpha;
            }
        }
        if (!Double.isFinite(bestMae)) {
            return new FittedForecastModel(ForecastModelType.SES, 0.0, 0.0, false, "SES_FITTING_FAILED");
        }
        return new FittedForecastModel(ForecastModelType.SES, bestAlpha, 0.0, true, "FITTED_ON_TRAIN");
    }

    public static FittedForecastModel fitHolt(List<DailyPricePoint> trainSeries) {
        if (trainSeries == null || trainSeries.size() < 3) {
            return new FittedForecastModel(ForecastModelType.HOLT, 0.0, 0.0, false, "INSUFFICIENT_TRAINING_SERIES");
        }
        double[] y = toValidatedDoubles(trainSeries);
        if (y == null) {
            return new FittedForecastModel(ForecastModelType.HOLT, 0.0, 0.0, false, "INVALID_TRAINING_VALUES");
        }

        double bestAlpha = 0.3;
        double bestBeta = 0.1;
        double bestMae = Double.POSITIVE_INFINITY;
        for (double alpha : HOLT_PARAM_GRID) {
            for (double beta : HOLT_PARAM_GRID) {
                double mae = computeHoltTrainingMae(y, alpha, beta);
                if (Double.isFinite(mae) && mae < bestMae) {
                    bestMae = mae;
                    bestAlpha = alpha;
                    bestBeta = beta;
                }
            }
        }
        if (!Double.isFinite(bestMae)) {
            return new FittedForecastModel(ForecastModelType.HOLT, 0.0, 0.0, false, "HOLT_FITTING_FAILED");
        }
        return new FittedForecastModel(ForecastModelType.HOLT, bestAlpha, bestBeta, true, "FITTED_ON_TRAIN");
    }

    /**
     * Produces a point forecast {@code Y_hat(origin + horizon)} using ONLY observations
     * at indices {@code [0 .. originIndex]} and frozen model parameters.
     */
    public static BigDecimal forecastAtOrigin(
            List<DailyPricePoint> fullSeries,
            int originIndex,
            int horizonDays,
            FittedForecastModel model) {
        if (fullSeries == null || originIndex < 0 || originIndex >= fullSeries.size()) {
            throw new IllegalArgumentException("Invalid originIndex: " + originIndex);
        }
        if (horizonDays <= 0) {
            throw new IllegalArgumentException("horizonDays must be positive");
        }
        if (model == null || model.modelType() == ForecastModelType.NAIVE_DRIFT || !model.fitted()) {
            return fullSeries.get(originIndex).priceUsd().setScale(2, RoundingMode.HALF_UP);
        }

        List<DailyPricePoint> prefix = fullSeries.subList(0, originIndex + 1);
        double[] y = toValidatedDoubles(prefix);
        if (y == null) {
            throw new IllegalArgumentException("Invalid price values in prefix up to origin " + originIndex);
        }

        if (model.modelType() == ForecastModelType.SES) {
            double level = y[0];
            double alpha = model.alpha();
            for (int t = 1; t < y.length; t++) {
                level = alpha * y[t] + (1.0 - alpha) * level;
            }
            if (!Double.isFinite(level) || level < 0.0) {
                throw new IllegalStateException("SES produced invalid forecast: " + level);
            }
            return BigDecimal.valueOf(level).setScale(2, RoundingMode.HALF_UP);
        }

        // HOLT
        if (y.length < 2) {
            return fullSeries.get(originIndex).priceUsd().setScale(2, RoundingMode.HALF_UP);
        }
        double level = y[0];
        double trend = y[1] - y[0];
        double alpha = model.alpha();
        double beta = model.beta();
        for (int t = 1; t < y.length; t++) {
            double prevLevel = level;
            level = alpha * y[t] + (1.0 - alpha) * (level + trend);
            trend = beta * (level - prevLevel) + (1.0 - beta) * trend;
        }
        double forecast = level + horizonDays * trend;
        if (!Double.isFinite(forecast) || forecast < 0.0) {
            // Defensive fallback to Naive Drift if linear extrapolation goes negative or non-finite
            return fullSeries.get(originIndex).priceUsd().setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(forecast).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Compares Holt against Naive Drift on MAE over non-overlapping test origins.
     * Falls back to Naive Drift if test points < 5 or Holt MAE >= Naive Drift MAE.
     */
    public static BenchmarkComparisonResult benchmarkHoltAgainstNaive(
            List<DailyPricePoint> fullSeries,
            List<Integer> testOrigins,
            int horizonDays,
            FittedForecastModel holtModel) {
        if (testOrigins == null || testOrigins.size() < MIN_BENCHMARK_TEST_POINTS) {
            int count = testOrigins == null ? 0 : testOrigins.size();
            return new BenchmarkComparisonResult(
                    null, null, count, ForecastModelType.NAIVE_DRIFT,
                    "INSUFFICIENT_BENCHMARK_POINTS");
        }
        if (holtModel == null || !holtModel.fitted()) {
            return new BenchmarkComparisonResult(
                    null, null, testOrigins.size(), ForecastModelType.NAIVE_DRIFT,
                    "HOLT_NOT_FITTED");
        }

        FittedForecastModel naive = new FittedForecastModel(ForecastModelType.NAIVE_DRIFT, 0, 0, true, "BENCHMARK");
        BigDecimal holtAbsErrSum = BigDecimal.ZERO;
        BigDecimal naiveAbsErrSum = BigDecimal.ZERO;

        for (int origin : testOrigins) {
            BigDecimal actual = fullSeries.get(origin + horizonDays).priceUsd();
            BigDecimal holtPred = forecastAtOrigin(fullSeries, origin, horizonDays, holtModel);
            BigDecimal naivePred = forecastAtOrigin(fullSeries, origin, horizonDays, naive);
            holtAbsErrSum = holtAbsErrSum.add(actual.subtract(holtPred).abs());
            naiveAbsErrSum = naiveAbsErrSum.add(actual.subtract(naivePred).abs());
        }

        BigDecimal n = BigDecimal.valueOf(testOrigins.size());
        BigDecimal holtMae = holtAbsErrSum.divide(n, 4, RoundingMode.HALF_UP);
        BigDecimal naiveMae = naiveAbsErrSum.divide(n, 4, RoundingMode.HALF_UP);

        if (holtMae.compareTo(naiveMae) < 0) {
            return new BenchmarkComparisonResult(holtMae, naiveMae, testOrigins.size(),
                    ForecastModelType.HOLT, "HOLT_BEATS_NAIVE_DRIFT");
        }
        return new BenchmarkComparisonResult(holtMae, naiveMae, testOrigins.size(),
                ForecastModelType.NAIVE_DRIFT, "HOLT_MAE_EXCEEDED_OR_EQUALED_NAIVE_DRIFT");
    }

    private static double computeSesTrainingMae(double[] y, double alpha) {
        double level = y[0];
        double absErrSum = 0.0;
        for (int t = 1; t < y.length; t++) {
            absErrSum += Math.abs(y[t] - level);
            level = alpha * y[t] + (1.0 - alpha) * level;
        }
        return absErrSum / (y.length - 1);
    }

    private static double computeHoltTrainingMae(double[] y, double alpha, double beta) {
        double level = y[0];
        double trend = y[1] - y[0];
        double absErrSum = 0.0;
        for (int t = 1; t < y.length; t++) {
            double pred = level + trend;
            if (!Double.isFinite(pred) || pred < 0.0) {
                return Double.POSITIVE_INFINITY;
            }
            absErrSum += Math.abs(y[t] - pred);
            double prevLevel = level;
            level = alpha * y[t] + (1.0 - alpha) * (level + trend);
            trend = beta * (level - prevLevel) + (1.0 - beta) * trend;
        }
        return absErrSum / (y.length - 1);
    }

    private static double[] toValidatedDoubles(List<DailyPricePoint> series) {
        double[] arr = new double[series.size()];
        for (int i = 0; i < series.size(); i++) {
            BigDecimal p = series.get(i).priceUsd();
            if (p == null || p.compareTo(BigDecimal.ZERO) < 0) {
                return null;
            }
            double d = p.doubleValue();
            if (!Double.isFinite(d)) {
                return null;
            }
            arr[i] = d;
        }
        return arr;
    }
}
