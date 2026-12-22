package org.aksw.jena.resourceviews.codegen.parse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A normalized, source-level view of a Java annotation usage.
 *
 * <p>The code generator works purely on syntax (the annotated types are usually not compiled yet when generation
 * runs), so annotation member values are kept as strings rather than evaluated: string literals stay strings, class
 * literals ({@code X.class}) become {@link ClassRef}s, arrays become lists and nested annotations become nested
 * {@link Ann} instances. Anything else falls back to the source text of the expression (booleans are converted).</p>
 */
public record Ann(String simpleName, Map<String, Object> members) {

	public static Ann marker(String simpleName) {
		return new Ann(simpleName, Map.of());
	}

	public boolean has(String memberName) {
		return members.containsKey(memberName);
	}

	/**
	 * The value of a string-literal member; for single-member annotations ({@code @Iri("...")}) the implicit member
	 * is named {@code value}.
	 */
	public Optional<String> stringMember(String memberName) {
		Object v = members.get(memberName);
		return Optional.ofNullable(v).filter(String.class::isInstance).map(String.class::cast);
	}

	/** All class-literal type names (as written) of a {@code Class<?>[]} or single {@code Class<?>} member. */
	public List<String> classListMember(String memberName) {
		Object v = members.get(memberName);
		List<Object> items;
		if(v instanceof List<?> list) {
			items = new ArrayList<>(list);
		} else if(v == null) {
			items = List.of();
		} else {
			items = List.of(v);
		}
		return items.stream()
				.map(item -> item instanceof ClassRef cr ? cr.typeNameAsWritten() : null)
				.filter(s -> s != null)
				.toList();
	}

	/** All nested annotations of a member (e.g. the {@code @Namespace(...)} elements of {@code @Namespaces({...})}). */
	public List<Ann> annListMember(String memberName) {
		Object v = members.get(memberName);
		List<Object> items;
		if(v instanceof List<?> list) {
			items = new ArrayList<>(list);
		} else if(v == null) {
			items = List.of();
		} else {
			items = List.of(v);
		}
		return items.stream()
				.filter(Ann.class::isInstance)
				.map(Ann.class::cast)
				.toList();
	}

	public Ann withMember(String memberName, Object value) {
		Map<String, Object> m = new LinkedHashMap<>(members);
		m.put(memberName, value);
		return new Ann(simpleName, Map.copyOf(m));
	}

	@Override
	public String toString() {
		return "@" + simpleName + members;
	}
}