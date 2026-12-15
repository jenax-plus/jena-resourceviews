package org.aksw.jena.resourceviews.benchmark;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.aksw.jenax.annotation.reprogen.Iri;
import org.aksw.jenax.annotation.reprogen.ResourceView;
import org.aksw.jenax.reprogen.core.JenaPluginUtils;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.vocabulary.RDFS;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.TimeUnit;

/**
 * Benchmark comparing Map views backed by an RDF graph (via the resource views
 * proxy mechanism) with a native Java HashMap — plus a plain-model baseline for
 * manual triple management. The Java map is expected to be significantly faster;
 * the purpose of this benchmark is to quantify the difference.
 * <p>
 * Originally {@code TestRdfMapPerformance} in jenax-reprogen-core (hand-rolled
 * ops/sec harness); converted to JMH.
 * <p>
 * Results on 2021-06-20 on xps 13 9360, warm state (old harness):
 * <pre>
 *    JavaMap Ops/Sec (by iterations): 2960170.0271932767
 *    RdfMap Ops/Sec (by iterations):    74452.90704329098
 * </pre>
 * Native java maps were roughly 50 times faster than going through the RDF layer
 * via the mapper-proxy mechanism.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
public class RdfMapBenchmark {

    public static final int MAX_KEY = 1000000;

    @ResourceView
    public interface RMap extends Resource {
        @Iri("urn:map")
        Map<Integer, Integer> getMap();
    }

    private Random rand;

    /** Baseline: native java map. */
    private Map<Integer, Integer> javaMap;

    /** The subject of this benchmark: a map view over an RDF model. */
    private Map<Integer, Integer> rdfMap;

    /** Baseline: manual management of a plain Jena model. */
    private Model model;
    private Resource resource;

    @Setup
    public void setup() {
        // The proxy implementation for the view interface must be registered before use
        JenaPluginUtils.registerResourceClasses(RMap.class);

        rand = new Random(0);
        javaMap = new HashMap<>();
        rdfMap = ModelFactory.createDefaultModel().createResource().as(RMap.class).getMap();
        model = ModelFactory.createDefaultModel();
        resource = model.createResource();
    }

    @Benchmark
    public void javaMapPut(Blackhole bh) {
        // Faithful to the original harness: one shared seeded Random, two draws per op
        bh.consume(javaMap.put(rand.nextInt(MAX_KEY), rand.nextInt(MAX_KEY)));
    }

    @Benchmark
    public void rdfMapPut(Blackhole bh) {
        bh.consume(rdfMap.put(rand.nextInt(MAX_KEY), rand.nextInt(MAX_KEY)));
    }

    @Benchmark
    public void plainModelPut(Blackhole bh) {
        RDFNode k = ResourceFactory.createTypedLiteral(rand.nextInt(MAX_KEY));
        Set<Resource> nodes = model.listSubjectsWithProperty(RDFS.label, k)
            .filterKeep(s -> !model.listSubjectsWithProperty(RDFS.seeAlso, s).toList().isEmpty()).toSet();
        if (nodes.isEmpty()) {
            Resource entry = model.createResource();
            resource.addProperty(RDFS.comment, entry);
            entry.addProperty(RDFS.seeAlso, k);
        }
        bh.consume(nodes.size());
    }
}