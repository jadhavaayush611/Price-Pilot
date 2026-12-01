package com.pricepilot.forecast.evaluation;

import java.util.Arrays;

/**
 * Pure Java 21 statistical functions for ADR-05 calibration tiers and distribution-shift monitoring:
 * empirical quantiles, exact Student's t quantiles, Shapiro-Wilk normality test (Royston AS R94),
 * Ljung-Box autocorrelation test, two-sample Kolmogorov-Smirnov test, and variance ratio.
 */
public final class StatisticalDiagnostics {

    public record ShapiroWilkResult(double statisticW, double pValue) {
    }

    public record LjungBoxResult(double statisticQ, int degreesOfFreedom, double pValue) {
    }

    public record KsTestResult(double statisticD, double pValue) {
    }

    private StatisticalDiagnostics() {
    }

    /**
     * Empirical quantile using linear interpolation (R Type 7: index = p * (n - 1)).
     */
    public static double empiricalQuantile(double[] values, double p) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("values must not be empty");
        }
        if (p < 0.0 || p > 1.0) {
            throw new IllegalArgumentException("p must be in [0, 1]");
        }
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        if (sorted.length == 1) {
            return sorted[0];
        }
        double pos = p * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = (int) Math.ceil(pos);
        if (lo == hi) {
            return sorted[lo];
        }
        double weight = pos - lo;
        return sorted[lo] * (1.0 - weight) + sorted[hi] * weight;
    }

    public static double sampleMean(double[] values) {
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum / values.length;
    }

    public static double sampleVariance(double[] values) {
        if (values.length < 2) {
            return 0.0;
        }
        double mean = sampleMean(values);
        double ss = 0.0;
        for (double v : values) {
            double d = v - mean;
            ss += d * d;
        }
        return ss / (values.length - 1);
    }

    /**
     * Exact Student's t quantile via monotonic bisection on the regularized incomplete beta CDF.
     */
    public static double studentTQuantile(int df, double p) {
        if (df < 1) {
            throw new IllegalArgumentException("Degrees of freedom must be >= 1");
        }
        if (p <= 0.0 || p >= 1.0) {
            throw new IllegalArgumentException("p must be strictly in (0, 1)");
        }
        if (Math.abs(p - 0.5) < 1e-15) {
            return 0.0;
        }
        boolean upper = p > 0.5;
        double target = upper ? p : 1.0 - p;

        double lo = 0.0;
        double hi = 1.0;
        while (studentTCdf(hi, df) < target) {
            hi *= 2.0;
        }
        for (int iter = 0; iter < 100; iter++) {
            double mid = 0.5 * (lo + hi);
            if (studentTCdf(mid, df) < target) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double q = 0.5 * (lo + hi);
        return upper ? q : -q;
    }

    public static double studentTCdf(double t, int df) {
        double x = df / (df + t * t);
        double ibeta = regularizedIncompleteBeta(x, 0.5 * df, 0.5);
        if (t >= 0.0) {
            return 1.0 - 0.5 * ibeta;
        }
        return 0.5 * ibeta;
    }

    /**
     * Shapiro-Wilk normality test (Royston AS R94 approximation for 3 <= n <= 5000).
     */
    public static ShapiroWilkResult shapiroWilk(double[] sample) {
        if (sample == null || sample.length < 3 || sample.length > 5000) {
            throw new IllegalArgumentException("Shapiro-Wilk requires 3 <= n <= 5000");
        }
        int n = sample.length;
        double[] x = sample.clone();
        Arrays.sort(x);

        double range = x[n - 1] - x[0];
        if (range == 0.0) {
            return new ShapiroWilkResult(1.0, 0.0);
        }

        double[] m = new double[n];
        double mSumSq = 0.0;
        for (int i = 0; i < n; i++) {
            double mi = normalQuantile((i + 1 - 0.375) / (n + 0.25));
            m[i] = mi;
            mSumSq += mi * mi;
        }

        double u = 1.0 / Math.sqrt(n);
        double[] a = new double[n];
        if (n == 3) {
            a[n - 1] = 0.707106781;
            a[0] = -a[n - 1];
        } else {
            double an = -2.706056 * Math.pow(u, 5) + 4.434685 * Math.pow(u, 4)
                    - 2.071190 * Math.pow(u, 3) - 0.147981 * u * u + 0.221157 * u + m[n - 1] / Math.sqrt(mSumSq);
            a[n - 1] = an;
            a[0] = -an;

            double phi;
            if (n <= 5) {
                phi = (mSumSq - 2.0 * m[n - 1] * m[n - 1]) / (1.0 - 2.0 * an * an);
                for (int i = 1; i < n - 1; i++) {
                    a[i] = m[i] / Math.sqrt(phi);
                }
            } else {
                double an1 = -3.582633 * Math.pow(u, 5) + 5.682633 * Math.pow(u, 4)
                        - 1.752461 * Math.pow(u, 3) - 0.293762 * u * u + 0.042981 * u + m[n - 2] / Math.sqrt(mSumSq);
                a[n - 2] = an1;
                a[1] = -an1;
                phi = (mSumSq - 2.0 * m[n - 1] * m[n - 1] - 2.0 * m[n - 2] * m[n - 2])
                        / (1.0 - 2.0 * an * an - 2.0 * an1 * an1);
                for (int i = 2; i < n - 2; i++) {
                    a[i] = m[i] / Math.sqrt(phi);
                }
            }
        }

        double mean = sampleMean(x);
        double ss = 0.0;
        double num = 0.0;
        for (int i = 0; i < n; i++) {
            double d = x[i] - mean;
            ss += d * d;
            num += a[i] * x[i];
        }
        if (ss == 0.0) {
            return new ShapiroWilkResult(1.0, 0.0);
        }
        double w = Math.min(1.0, (num * num) / ss);
        if (w >= 1.0 - 1e-12) {
            return new ShapiroWilkResult(1.0, 1.0);
        }

        double y = Math.log(1.0 - w);
        double z;
        if (n == 3) {
            double p = Math.max(0.0, Math.min(1.0, 1.0 - (6.0 / Math.PI) * Math.acos(Math.sqrt(w))));
            return new ShapiroWilkResult(w, p);
        } else if (n <= 11) {
            double gamma = 0.459 * n - 2.273;
            double mu = -0.0006714 * n * n * n + 0.025054 * n * n - 0.39978 * n + 0.5440;
            double sigma = Math.exp(-0.0020322 * n * n * n + 0.062767 * n * n - 0.77857 * n + 1.3822);
            double wy = -Math.log(gamma - y);
            z = (wy - mu) / sigma;
        } else {
            double lnN = Math.log(n);
            double mu = 0.0038915 * Math.pow(lnN, 3) - 0.083751 * lnN * lnN - 0.31082 * lnN - 1.5861;
            double sigma = Math.exp(0.0030302 * lnN * lnN - 0.082676 * lnN - 0.4803);
            z = (y - mu) / sigma;
        }

        double pValue = 1.0 - normalCdf(z);
        return new ShapiroWilkResult(w, Math.max(0.0, Math.min(1.0, pValue)));
    }

    /**
     * Ljung-Box Q-test for residual autocorrelation up to {@code maxLag}.
     */
    public static LjungBoxResult ljungBox(double[] residuals, int maxLag) {
        if (residuals == null || residuals.length < 4) {
            throw new IllegalArgumentException("Ljung-Box requires at least 4 residuals");
        }
        int n = residuals.length;
        int m = Math.max(1, Math.min(maxLag, n - 2));
        double mean = sampleMean(residuals);

        double denom = 0.0;
        for (double r : residuals) {
            double d = r - mean;
            denom += d * d;
        }
        if (denom == 0.0) {
            return new LjungBoxResult(0.0, m, 1.0);
        }

        double qSum = 0.0;
        for (int k = 1; k <= m; k++) {
            double num = 0.0;
            for (int t = k; t < n; t++) {
                num += (residuals[t] - mean) * (residuals[t - k] - mean);
            }
            double rk = num / denom;
            qSum += (rk * rk) / (n - k);
        }
        double q = n * (n + 2.0) * qSum;
        double pValue = chiSquareUpperTail(q, m);
        return new LjungBoxResult(q, m, pValue);
    }

    /**
     * Two-sample Kolmogorov-Smirnov test returning exact D statistic and asymptotic p-value.
     */
    public static KsTestResult twoSampleKolmogorovSmirnov(double[] sample1, double[] sample2) {
        if (sample1 == null || sample2 == null || sample1.length == 0 || sample2.length == 0) {
            throw new IllegalArgumentException("KS samples must not be empty");
        }
        double[] a = sample1.clone();
        double[] b = sample2.clone();
        Arrays.sort(a);
        Arrays.sort(b);

        int n1 = a.length;
        int n2 = b.length;
        int i = 0;
        int j = 0;
        double dMax = 0.0;

        while (i < n1 && j < n2) {
            double x = Math.min(a[i], b[j]);
            while (i < n1 && a[i] <= x) {
                i++;
            }
            while (j < n2 && b[j] <= x) {
                j++;
            }
            double diff = Math.abs((double) i / n1 - (double) j / n2);
            if (diff > dMax) {
                dMax = diff;
            }
        }

        double en = Math.sqrt((double) (n1 * n2) / (n1 + n2));
        double lambda = (en + 0.12 + 0.11 / en) * dMax;
        double pValue = kolmogorovSurvival(lambda);
        return new KsTestResult(dMax, pValue);
    }

    public static double varianceRatio(double[] recent, double[] baseline) {
        double vRecent = sampleVariance(recent);
        double vBase = sampleVariance(baseline);
        if (vBase == 0.0) {
            return vRecent == 0.0 ? 1.0 : Double.POSITIVE_INFINITY;
        }
        return vRecent / vBase;
    }

    private static double kolmogorovSurvival(double lambda) {
        if (lambda <= 0.0) {
            return 1.0;
        }
        double sum = 0.0;
        for (int k = 1; k <= 100; k++) {
            double term = Math.exp(-2.0 * k * k * lambda * lambda);
            sum += (k % 2 == 1 ? 1.0 : -1.0) * term;
            if (term < 1e-12) {
                break;
            }
        }
        return Math.max(0.0, Math.min(1.0, 2.0 * sum));
    }

    public static double normalCdf(double z) {
        return 0.5 * (1.0 + erf(z / Math.sqrt(2.0)));
    }

    /**
     * Acklam's inverse normal CDF approximation (relative error < 1.15e-9).
     */
    public static double normalQuantile(double p) {
        if (p <= 0.0 || p >= 1.0) {
            throw new IllegalArgumentException("p must be in (0, 1)");
        }
        double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00};

        double pLow = 0.02425;
        double pHigh = 1.0 - pLow;
        if (p < pLow) {
            double q = Math.sqrt(-2.0 * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
        }
        if (p <= pHigh) {
            double q = p - 0.5;
            double r = q * q;
            return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                    / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0);
        }
        double q = Math.sqrt(-2.0 * Math.log(1.0 - p));
        return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
    }

    private static double erf(double x) {
        double sign = x >= 0 ? 1.0 : -1.0;
        x = Math.abs(x);
        double t = 1.0 / (1.0 + 0.3275911 * x);
        double y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592)
                * t * Math.exp(-x * x);
        return sign * y;
    }

    private static double chiSquareUpperTail(double x, int df) {
        if (x <= 0.0) {
            return 1.0;
        }
        return regularizedGammaQ(0.5 * df, 0.5 * x);
    }

    private static double regularizedGammaQ(double a, double x) {
        if (x < a + 1.0) {
            return 1.0 - regularizedGammaPSeries(a, x);
        }
        return regularizedGammaQContinuedFraction(a, x);
    }

    private static double regularizedGammaPSeries(double a, double x) {
        double gln = logGamma(a);
        double ap = a;
        double sum = 1.0 / a;
        double del = sum;
        for (int n = 1; n <= 200; n++) {
            ap += 1.0;
            del *= x / ap;
            sum += del;
            if (Math.abs(del) < Math.abs(sum) * 1e-14) {
                break;
            }
        }
        return sum * Math.exp(-x + a * Math.log(x) - gln);
    }

    private static double regularizedGammaQContinuedFraction(double a, double x) {
        double gln = logGamma(a);
        double b = x + 1.0 - a;
        double c = 1.0 / 1e-30;
        double d = 1.0 / b;
        double h = d;
        for (int i = 1; i <= 200; i++) {
            double an = -i * (i - a);
            b += 2.0;
            d = an * d + b;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = b + an / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < 1e-14) {
                break;
            }
        }
        return Math.exp(-x + a * Math.log(x) - gln) * h;
    }

    private static double regularizedIncompleteBeta(double x, double a, double b) {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        double bt = Math.exp(logGamma(a + b) - logGamma(a) - logGamma(b) + a * Math.log(x) + b * Math.log(1.0 - x));
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return bt * betaContinuedFraction(x, a, b) / a;
        }
        return 1.0 - bt * betaContinuedFraction(1.0 - x, b, a) / b;
    }

    private static double betaContinuedFraction(double x, double a, double b) {
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < 1e-30) d = 1e-30;
        d = 1.0 / d;
        double h = d;
        for (int m = 1; m <= 200; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;
            h *= d * c;
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < 1e-14) {
                break;
            }
        }
        return h;
    }

    private static double logGamma(double z) {
        double[] c = {76.18009172947146, -86.50532032941677, 24.01409824083091,
                -1.231739572450155, 0.1208650973866179e-2, -0.5395239384953e-5};
        double x = z;
        double y = z;
        double tmp = x + 5.5;
        tmp -= (x + 0.5) * Math.log(tmp);
        double ser = 1.000000000190015;
        for (double v : c) {
            y += 1.0;
            ser += v / y;
        }
        return -tmp + Math.log(2.5066282746310005 * ser / x);
    }
}
