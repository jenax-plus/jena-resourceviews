package org.aksw.jena.resourceviews.collections.model;

import org.apache.jena.rdf.model.RDFNode;


public class ConverterFromRDFNodeMapper<T>
	extends ConverterFromNodeConverter<RDFNode, T>
{
	public ConverterFromRDFNodeMapper(NodeConverter<RDFNode, T> rdfNodeConverter) {
		super(rdfNodeConverter);
	}
}
