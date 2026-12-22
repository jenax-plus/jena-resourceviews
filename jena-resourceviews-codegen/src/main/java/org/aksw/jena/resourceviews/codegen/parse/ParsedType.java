package org.aksw.jena.resourceviews.codegen.parse;

import java.util.List;
import java.util.Optional;

/**
 * A type declaration as found in source, including nested types. {@code sourceFqn} uses the written form of nested
 * names ({@code com.example.Outer.Inner}); convert with {@link #toJvmName()} where a runtime class name is needed.
 */
public record ParsedType(
		String packageName,
		/** Written package-qualified name using dots for nesting, e.g. {@code com.example.TestOuter.Inner}. */
		String sourceFqn,
		/** Innermost simple name, e.g. {@code Inner}. */
		String simpleName,
		boolean isInterface,
		/** Super type names as written (extends and implements / interface extends clauses). */
		List<String> superTypeNames,
		boolean hasTypeParameters,
		List<ParsedMethod> declaredMethods,
		List<Ann> annotations) {

	public Optional<Ann> annotation(String simpleName) {
		return annotations.stream()
				.filter(a -> a.simpleName().equals(simpleName))
				.findFirst();
	}

	public List<Ann> annotationsOf(String simpleName) {
		return annotations.stream()
				.filter(a -> a.simpleName().equals(simpleName))
				.toList();
	}

	public boolean hasAnnotation(String simpleName) {
		return annotation(simpleName).isPresent();
	}

	/** The JVM binary name form: inner segments joined with {@code $}, e.g. {@code com.example.TestOuter$Inner}. */
	public String toJvmName() {
		if(packageName == null || packageName.isEmpty()) {
			return sourceFqn.replace('.', '$');
		}
		String rel = sourceFqn.substring(packageName.length() + 1);
		return packageName + "." + rel.replace('.', '$');
	}
}