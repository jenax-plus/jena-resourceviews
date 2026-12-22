package org.aksw.jena.resourceviews.codegen.parse;

import java.util.List;

/**
 * A method as declared (or inherited) in source: signature parts kept as written plus normalized annotations.
 */
public record ParsedMethod(
		String name,
		TypeNameInfo returnType,
		List<TypeNameInfo> paramTypes,
		List<String> paramNames,
		boolean isDefault,
		boolean isStatic,
		List<Ann> annotations) {

	/** A key identifying this method for override/dedup purposes across a type hierarchy. */
	public String signatureKey() {
		StringBuilder sb = new StringBuilder(name);
		sb.append('(');
		for(int i = 0; i < paramTypes.size(); ++i) {
			if(i > 0) {
				sb.append(',');
			}
			sb.append(paramTypes.get(i).asWritten());
		}
		return sb.toString();
	}

	public List<Ann> annotationsOf(String simpleName) {
		return annotations.stream()
				.filter(a -> a.simpleName().equals(simpleName))
				.toList();
	}

	public boolean hasAnnotation(String simpleName) {
		return !annotationsOf(simpleName).isEmpty();
	}
}