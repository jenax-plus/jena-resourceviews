package org.aksw.jena.resourceviews.collections.map;

import java.util.Map;

import org.apache.jena.rdf.model.Resource;

public interface RdfMap<K, V extends Resource>
    extends Map<K, V>
{
    Resource allocate(K key);
}
