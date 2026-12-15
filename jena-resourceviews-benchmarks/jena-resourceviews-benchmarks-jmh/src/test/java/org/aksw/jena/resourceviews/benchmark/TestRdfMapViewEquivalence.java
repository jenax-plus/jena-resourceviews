package org.aksw.jena.resourceviews.benchmark;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.aksw.jenax.reprogen.core.JenaPluginUtils;
import org.apache.jena.rdf.model.ModelFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Correctness check for the RDF-backed map view benchmarked in {@link RdfMapBenchmark}:
 * applying identical seeded put operations to a native HashMap and to the mapper-proxy
 * map view must yield equal maps.
 * <p>
 * Carried over from the correctness assertion embedded in jenax's old
 * {@code TestRdfMapPerformance#benchmarkMapOpsPerSecByIterations}. Runs in every build
 * (unlike the benchmark itself) — it takes seconds, not minutes.
 */
public class TestRdfMapViewEquivalence {

    public static final int NUM_OPERATIONS = 100_000;

    @Test
    public void rdfMapViewMatchesJavaMap() {
        JenaPluginUtils.registerResourceClasses(RdfMapBenchmark.RMap.class);

        Map<Integer, Integer> javaMap = new HashMap<>();
        Map<Integer, Integer> rdfMap = ModelFactory.createDefaultModel().createResource()
            .as(RdfMapBenchmark.RMap.class).getMap();

        // Independent seeded generators, as in the original test: both maps receive
        // the same sequence of (key, value) pairs.
        Random randJava = new Random(0);
        Random randRdf = new Random(0);
        for (int i = 0; i < NUM_OPERATIONS; i++) {
            javaMap.put(randJava.nextInt(RdfMapBenchmark.MAX_KEY), randJava.nextInt(RdfMapBenchmark.MAX_KEY));
            rdfMap.put(randRdf.nextInt(RdfMapBenchmark.MAX_KEY), randRdf.nextInt(RdfMapBenchmark.MAX_KEY));
        }

        Assertions.assertEquals(javaMap, rdfMap);
    }
}