package org.aksw.jena.resourceviews.codegen.parse;

import java.util.List;
import java.util.Map;

/**
 * One parsed compilation unit: its package, import structure and the (possibly nested) types it declares.
 */
public record SourceUnit(
		String fileNameHint,
		String packageName,
		/** Simple name to fully-qualified name, from single-type imports. */
		Map<String, String> singleTypeImports,
		/** Package names from on-demand ({@code x.y.*}) imports. */
		List<String> starImports,
		List<ParsedType> types) {

	public ParsedType type(String sourceFqn) {
		return types.stream()
				.filter(t -> t.sourceFqn().equals(sourceFqn))
				.findFirst()
				.orElse(null);
	}
}