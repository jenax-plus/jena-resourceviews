package org.aksw.jena.resourceviews.shacl.schema;

import java.util.Collection;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

public interface NodeSchema {
    PropertySchema createPropertySchema(Node predicate, boolean isForward);

    // NOTE: the original jenax NodeSchema also declared Set<TripleFilter> getGenericPatterns();
    // dropped during extraction — it was unused here and would drag in a heavy util closure.

    Collection<? extends PropertySchema> getPredicateSchemas();
//    NodeGraphView instantiate(Node node);


    default Stream<Triple> streamMatchingTriples(Node source, Graph sourceGraph) {
        return getPredicateSchemas().stream().flatMap(ps -> ps.streamMatchingTriples(source, sourceGraph));
    }

    /**
     * Copy triples that match the predicate specification from the source graph into
     * the target graph.
     *
     * @param source
     * @param targetGraph
     * @param sourceGraph
     */
    // XXX Perhaps move to util function?
    default long copyMatchingTriples(Node source, Graph targetGraph, Graph sourceGraph) {
        long result = 0;

        for (PropertySchema predicateSchema : getPredicateSchemas()) {
            long contrib = predicateSchema.copyMatchingTriples(source, targetGraph, sourceGraph);
            result += contrib;
        }

        return result;
    }
}
