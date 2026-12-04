package com.pricepilot.forecast;

import com.pricepilot.forecast.evaluation.DailyPricePoint;
import com.pricepilot.forecast.evaluation.FittedForecastModel;
import com.pricepilot.forecast.evaluation.PointForecastModels;
import com.pricepilot.forecast.evaluation.ResampledDailySeries;
import com.pricepilot.forecast.evaluation.UtcDailySeriesResampler;
import com.pricepilot.priceobservation.PriceObservationEntity;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@OutputTimeUnit(TimeUnit.MILLISECONDS)
public class Wu04ForecastJmhBenchmark {

    public static final int SERIES_COUNT = 1000;
    private static final Instant FIXED_AS_OF = Instant.parse("2026-12-01T23:59:59Z");

    @State(Scope.Benchmark)
    public static class CorpusState {
        List<PriceObservationEntity>[] corpus;

        @Setup(Level.Trial)
        @SuppressWarnings("unchecked")
        public void setUp() {
            corpus = new List[SERIES_COUNT];
            Instant startDay = FIXED_AS_OF.minus(90, ChronoUnit.DAYS);
            for (int s = 0; s < SERIES_COUNT; s++) {
                Random rng = new Random(1000L + s);
                double basePrice = 50.0 + (s % 450) * 1.25;
                double slope = ((s % 21) - 10) * 0.08;
                List<PriceObservationEntity> obs = new ArrayList<>(64);
                for (int day = 0; day <= 90; day++) {
                    if (day > 0 && day < 90 && rng.nextDouble() < 0.25) {
                        continue; // irregular observation cadence
                    }
                    double noise = (rng.nextDouble() - 0.5) * 6.0;
                    double price = Math.max(5.0, basePrice + slope * day + noise);
                    BigDecimal bd = BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP);
                    Instant observedAt = startDay.plus(day, ChronoUnit.DAYS).minus(rng.nextInt(12), ChronoUnit.HOURS);
                    obs.add(PriceObservationEntity.builder()
                            .id(new UUID(s, day))
                            .providerId("bench-provider")
                            .sourceIdentifier("bench-src-" + s)
                            .rawPrice(bd)
                            .rawCurrency("USD")
                            .canonicalPrice(bd)
                            .canonicalCurrency("USD")
                            .exchangeRate(BigDecimal.ONE)
                            .exchangeRateSource("IDENTITY")
                            .exchangeRateTimestamp(observedAt)
                            .observedAt(observedAt)
                            .provenanceType("CATALOG")
                            .verificationStatus("VERIFIED")
                            .createdAt(observedAt)
                            .build());
                }
                corpus[s] = List.copyOf(obs);
            }
        }
    }

    @State(Scope.Thread)
    public static class ThreadCursor {
        private static final AtomicInteger THREAD_SEQ = new AtomicInteger(0);
        int index;

        @Setup(Level.Trial)
        public void init() {
            index = (THREAD_SEQ.getAndIncrement() * 137) % SERIES_COUNT;
        }

        List<PriceObservationEntity> nextSeries(CorpusState state) {
            int i = index;
            index = (i + 1) % SERIES_COUNT;
            return state.corpus[i];
        }
    }

    @Benchmark
    public void wu04CoreForecastSingleSeries(CorpusState corpus, ThreadCursor cursor, Blackhole bh) {
        List<PriceObservationEntity> raw = cursor.nextSeries(corpus);
        ResampledDailySeries resampled = UtcDailySeriesResampler.resample(raw, FIXED_AS_OF);
        List<DailyPricePoint> points = resampled.points();
        if (points.size() < 3) {
            bh.consume(resampled);
            return;
        }
        FittedForecastModel ses = PointForecastModels.fitSes(points);
        FittedForecastModel holt = PointForecastModels.fitHolt(points);
        int origin = points.size() - 1;
        BigDecimal f7 = PointForecastModels.forecastAtOrigin(points, origin, 7, holt);
        BigDecimal f14 = PointForecastModels.forecastAtOrigin(points, origin, 14, holt);
        BigDecimal f30 = PointForecastModels.forecastAtOrigin(points, origin, 30, holt);
        bh.consume(ses);
        bh.consume(f7);
        bh.consume(f14);
        bh.consume(f30);
    }

    public static void main(String[] args) throws Exception {
        int[] concurrencies = {1, 2, 4, 8, 16, 32, 64, 100};
        String outDir = args.length > 0 ? args[0] : "target/jmh-results";
        new java.io.File(outDir).mkdirs();

        for (int threads : concurrencies) {
            String jsonOut = outDir + "/jmh-t" + threads + ".json";
            Options opt = new OptionsBuilder()
                    .include(Wu04ForecastJmhBenchmark.class.getSimpleName())
                    .mode(org.openjdk.jmh.annotations.Mode.SampleTime)
                    .mode(org.openjdk.jmh.annotations.Mode.Throughput)
                    .timeUnit(TimeUnit.MILLISECONDS)
                    .warmupIterations(3)
                    .warmupTime(TimeValue.seconds(1))
                    .measurementIterations(5)
                    .measurementTime(TimeValue.seconds(1))
                    .forks(1)
                    .threads(threads)
                    .jvmArgs("-Xms512m", "-Xmx1024m")
                    .resultFormat(ResultFormatType.JSON)
                    .result(jsonOut)
                    .build();
            Collection<RunResult> results = new Runner(opt).run();
            System.out.println("COMPLETED_THREADS=" + threads + " RESULTS=" + results.size());
        }
    }
}
