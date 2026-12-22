package org.aksw.jena.resourceviews.codegen.analyze;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aksw.jena.resourceviews.codegen.parse.Ann;
import org.aksw.jena.resourceviews.codegen.parse.ParsedType;

/**
 * Namespace/prefix handling mirroring the runtime path:
 *
 * <ul>
 * <li>The seed mapping is what the caller provides (the Maven plugin seeds it from
 *     {@code DefaultPrefixes.get()} so expansion matches the runtime scan path).</li>
 * <li>{@code @Namespace} / {@code @Namespaces} annotations on a view type and its scanned supertypes extend it.
 *     The runtime visits super types before the type itself ({@code MapperProxyUtils.readPrefixesFromClass}), so
 *     an annotation closer to the subtype overrides one further up - replicated here by applying the closure in
 *     reverse (most-derived first is wrong; runtime applies supers first, then this class, i.e. LAST writer wins
 *     with this type's annotations taking precedence).</li>
 * <li>{@code @Iri} values are expanded like {@code PrefixMapping.expandPrefix}: a known prefix before the colon
 *     is replaced by its URI, anything else (unknown prefixes, plain URIs) passes through unchanged.</li>
 * <li>{@code @IriNs} values are used verbatim when they contain a colon (a namespace URI or already-qualified
 *     form), otherwise looked up as a prefix name; the bean property name is appended. A missing prefix is an
 *     error - matching the runtime's RuntimeException, surfaced here as an analysis problem.</li>
 * </ul>
 */
public class PrefixContext {

	private final Map<String, String> prefixes;

	public PrefixContext(Map<String, String> seed) {
		this.prefixes = new LinkedHashMap<>(seed);
	}

	public Map<String, String> getPrefixes() {
		return Map.copyOf(prefixes);
	}

	/**
	 * Extends the mapping with {@code @Namespace}/{@code @Namespaces} annotations found on the type and its
	 * scanned supertypes (supers first, so this type's own annotation wins - mirroring readPrefixesFromClass).
	 *
	 * @param closureTypes the scanned supertypes of the view, in DFS order from ViewScan.scanClosure
	 */
	public void applyViewAnnotations(ParsedType view, List<ParsedType> closureTypes) {
		// Supers first (runtime recurses into superclass/interfaces before reading this class's annotations);
		// the view itself last so its annotation overrides inherited ones.
		List<ParsedType> ordered = new ArrayList<>(closureTypes);
		ordered.add(view);
		for(ParsedType t : ordered) {
			for(Ann nss : t.annotationsOf("Namespaces")) {
				for(Ann ns : nss.annListMember("value")) {
					addFromAnnotation(ns, t.sourceFqn());
				}
			}
			for(Ann ns : t.annotationsOf("Namespace")) {
				addFromAnnotation(ns, t.sourceFqn());
			}
		}
	}

	private void addFromAnnotation(Ann ns, String sourceOf) {
		String prefix = ns.stringMember("prefix").orElse(null);
		String uri = ns.stringMember("value").orElse(null);
		if(prefix == null || uri == null) {
			throw new IllegalArgumentException("@Namespace on " + sourceOf + " needs both 'prefix' and 'value' members");
		}
		prefixes.put(prefix, uri);
	}

	/** Mirror of PrefixMapping.expandPrefix for the simple single-colon form used by @Iri values. */
	public String expandIri(String iriValue) {
		int colon = iriValue.indexOf(':');
		if(colon <= 0 || colon == iriValue.length() - 1) {
			return iriValue;
		}
		String prefixPart = iriValue.substring(0, colon);
		String uri = prefixes.get(prefixPart);
		if(uri == null) {
			// Unknown prefix or a full URI (e.g. http://...) - Jena leaves it unchanged in this situation
			return iriValue;
		}
		return uri + iriValue.substring(colon + 1);
	}

	public String getPrefixUri(String prefixName) {
		return prefixes.get(prefixName);
	}

	public record ExpansionResult(List<String> iris, List<String> problems) {

		public boolean hasProblems() {
			return !problems.isEmpty();
		}
	}
}