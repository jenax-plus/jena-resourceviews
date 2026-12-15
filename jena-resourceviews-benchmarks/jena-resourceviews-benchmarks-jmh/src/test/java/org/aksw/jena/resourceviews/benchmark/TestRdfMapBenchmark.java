package org.aksw.jena.resourceviews.benchmark;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

/**
 * JUnit launcher for {@link RdfMapBenchmark}, following the jena-forks benchmarks idiom:
 * a test launches the JMH {@link Runner} programmatically.
 * <p>
 * The benchmark is skipped in normal builds (the aggregator declares
 * {@code benchmark.skip=true}). Opt in with:
 * <pre>
 *     mvn test -Dbenchmark.skip=false -pl jena-resourceviews-benchmarks/jena-resourceviews-benchmarks-jmh
 * </pre>
 * This launcher uses a smoke configuration — enough iterations to prove the harness
 * runs end-to-end, not statistically meaningful numbers. See the module README for
 * running full benchmarks.
 */
@EnabledIfSystemProperty(named = "benchmark.skip", matches = "false")
public class TestRdfMapBenchmark {

    @Test
    public void benchmark() throws Exception {
        Options options = new OptionsBuilder()
            .include(RdfMapBenchmark.class.getName())
            .mode(Mode.Throughput)
            .timeUnit(TimeUnit.SECONDS)
            .forks(1)
            .threads(1)
            // Smoke configuration: short but non-trivial runs
            .warmupIterations(2).warmupTime(TimeValue.milliseconds(300))
            .measurementIterations(3).measurementTime(TimeValue.milliseconds(500))
            .shouldFailOnError(true)
            .resultFormat(ResultFormatType.JSON)
            .result(RdfMapBenchmark.class.getSimpleName() + "_"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".json")
            .build();

        Collection<RunResult> runResults = new Runner(options).run();
        Assertions.assertNotNull(runResults);
    }
}