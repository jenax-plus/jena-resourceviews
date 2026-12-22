package org.aksw.jena.resourceviews.codegen.analyze;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.aksw.jena.resourceviews.codegen.parse.ParsedType;
import org.aksw.jena.resourceviews.codegen.parse.SourceUnit;

/**
 * The scan index built from all parsed source units: source-FQN to type lookup plus the per-unit import
 * information needed to resolve written type names.
 *
 * <p>Name resolution follows plain Java scoping rules in this order:</p>
 * <ol>
 * <li>a name containing a dot is taken as fully qualified (as written);</li>
 * <li>single-type imports of the declaring unit;</li>
 * <li>the type's own package (when present in the scan);</li>
 * <li>{@code java.lang} / {@code java.util} well-known names.</li>
 * </ol>
 *
 * <p>Type arguments and item types are only ever used as <em>written names</em>: the generator does not need to
 * know what they refer to, it mirrors them into the emitted source where the consumer's compiler resolves them.
 * Resolution here exists for classification decisions (collection-ness, map-ness) and cross-method type pairing.</p>
 */
public class ViewScan {

	/** Well-known java.lang / java.util simple names used by collection-ness checks and emitted signatures. */
	private static final Map<String, String> WELL_KNOWN = Map.ofEntries(
		Map.entry("String", "java.lang.String"),
		Map.entry("Object", "java.lang.Object"),
		Map.entry("Class", "java.lang.Class"),
		Map.entry("Iterable", "java.lang.Iterable"),
		Map.entry("CharSequence", "java.lang.CharSequence"),
		Map.entry("Boolean", "java.lang.Boolean"),
		Map.entry("Byte", "java.lang.Byte"),
		Map.entry("Short", "java.lang.Short"),
		Map.entry("Integer", "java.lang.Integer"),
		Map.entry("Long", "java.lang.Long"),
		Map.entry("Float", "java.lang.Float"),
		Map.entry("Double", "java.lang.Double"),
		Map.entry("Character", "java.lang.Character"),
		Map.entry("Number", "java.lang.Number"),
		Map.entry("Set", "java.util.Set"),
		Map.entry("List", "java.util.List"),
		Map.entry("Collection", "java.util.Collection"),
		Map.entry("Map", "java.util.Map"),
		Map.entry("Iterator", "java.util.Iterator")
	);

	private final Map<String, ParsedType> typesBySourceFqn;
	private final Map<String, SourceUnit> unitsByPackage;
	private final Map<String, SourceUnit> unitsByTypeFqn;

	public ViewScan(List<SourceUnit> units) {
		this.typesBySourceFqn = new LinkedHashMap<>();
		this.unitsByPackage = new LinkedHashMap<>();
		this.unitsByTypeFqn = new LinkedHashMap<>();
		for(SourceUnit u : units) {
			unitsByPackage.put(u.packageName(), u);
			for(ParsedType t : u.types()) {
				typesBySourceFqn.put(t.sourceFqn(), t);
				unitsByTypeFqn.put(t.sourceFqn(), u);
			}
		}
	}

	public Optional<ParsedType> type(String sourceFqn) {
		return Optional.ofNullable(typesBySourceFqn.get(sourceFqn));
	}

	/** The compilation unit a scanned type was parsed from (null when unknown). */
	public SourceUnit unitOf(String typeSourceFqn) {
		return unitsByTypeFqn.get(typeSourceFqn);
	}

	public List<ParsedType> allTypes() {
		return List.copyOf(typesBySourceFqn.values());
	}

	/** True when the type is declared within this scan (as opposed to living on a dependency classpath). */
	public boolean isInScan(String sourceFqn) {
		return typesBySourceFqn.containsKey(sourceFqn);
	}

	/**
	 * Resolves a written type name in the context of a declaring unit to a fully-qualified dotted name,
	 * or empty when it cannot be resolved from the scan. Primitive names are returned as-is.
	 */
	public Optional<String> resolveTypeName(SourceUnit unit, String typeNameAsWritten) {
		String raw = stripGenericPart(typeNameAsWritten).trim();
		if(raw.isEmpty()) {
			return Optional.empty();
		}
		if(isPrimitive(raw)) {
			return Optional.of(raw);
		}
		// Qualified names are taken as written - the scan uses standard Java naming for packages
		if(raw.contains(".")) {
			return Optional.of(normalizeQualified(raw));
		}
		// Single-type imports of the declaring unit win over same-package and java.lang
		String imported = unit.singleTypeImports().get(raw);
		if(imported != null) {
			return Optional.of(normalizeQualified(stripGenericPart(imported)));
		}
		// Types declared within the same compilation unit (nested types, or side-by-side package-private types
		// in one file) are visible without qualification - check for a unique simple-name match first.
		ParsedType local = findUniqueSimpleName(unit, raw);
		if(local != null) {
			return Optional.of(local.sourceFqn());
		}
		// Same package: a type actually declared in this scan shadows java.lang (JLS simple-name rules).
		String pkg = unit.packageName();
		if(pkg != null && !pkg.isEmpty()) {
			String candidate = pkg + "." + raw;
			if(typesBySourceFqn.containsKey(candidate)) {
				return Optional.of(candidate);
			}
		}
		// java.lang / java.util well-known names come next - a simple name like String/Set/Class that is NOT
		// declared in this scan must resolve to the JDK, never to a hypothetical same-package type.
		String wellKnown = WELL_KNOWN.get(raw);
		if(wellKnown != null) {
			return Optional.of(wellKnown);
		}
		// Last resort: accept the same-package candidate - e.g. a companion type in another file of this package
		// that was not part of this scan. Consumers compile against the full source set, so the name resolves there.
		if(pkg != null && !pkg.isEmpty()) {
			return Optional.of(pkg + "." + raw);
		}
		return Optional.empty();
	}

	/**
	 * Resolves a written type name given only its declaring package - no import information is applied, so prefer
	 * {@link #resolveTypeName(SourceUnit, String)} whenever the originating unit is known. Used for merge contexts
	 * where a supertype was found without retaining its compilation unit.
	 */
	public Optional<String> resolveTypeName(String packageName, String typeNameAsWritten) {
		String raw = stripGenericPart(typeNameAsWritten).trim();
		if(raw.isEmpty()) {
			return Optional.empty();
		}
		if(isPrimitive(raw)) {
			return Optional.of(raw);
		}
		if(raw.contains(".")) {
			return Optional.of(normalizeQualified(raw));
		}
		if(WELL_KNOWN.containsKey(raw)) {
			return Optional.of(WELL_KNOWN.get(raw));
		}
		String candidate = (packageName == null || packageName.isEmpty()) ? raw : packageName + "." + raw;
		return Optional.of(candidate);
	}

	public static boolean isPrimitive(String s) {
		return switch(s) {
			case "int", "long", "boolean", "double", "float", "short", "byte", "char", "void" -> true;
			default -> false;
		};
	}

	/** The uniquely named type declared in the unit with this simple name, or null when absent/ambiguous. */
	private static ParsedType findUniqueSimpleName(SourceUnit unit, String simpleName) {
		ParsedType found = null;
		for(ParsedType t : unit.types()) {
			if(t.simpleName().equals(simpleName)) {
				if(found != null) {
					return null; // ambiguous - refuse to guess
				}
				found = t;
			}
		}
		return found;
	}

	/** Strips any {@code <...>} generic part from a written type name. */
	public static String stripGenericPart(String typeNameAsWritten) {
		int open = typeNameAsWritten.indexOf('<');
		return open < 0 ? typeNameAsWritten : typeNameAsWritten.substring(0, open);
	}

	private String normalizeQualified(String fqn) {
		// Remove a possible ".class"-like suffix? Not applicable here; keeps whitespace-clean names only.
		return fqn.trim();
	}

	/** True when the written (or resolved) name denotes java.lang.Iterable or one of its known collection families. */
	public boolean isCollectionFamily(String resolvedOrWrittenFqn) {
		String fqn = stripGenericPart(resolvedOrWrittenFqn).trim();
		return switch(fqn) {
			case "java.lang.Iterable", "java.util.Collection", "java.util.Set", "java.util.List" -> true;
			default -> false;
		};
	}

	public boolean isListType(String resolvedOrWrittenFqn) {
		return "java.util.List".equals(stripGenericPart(resolvedOrWrittenFqn).trim());
	}

	public boolean isMapType(String resolvedOrWrittenFqn) {
		return "java.util.Map".equals(stripGenericPart(resolvedOrWrittenFqn).trim());
	}

	/**
	 * Walks the super type closure of {@code start} within this scan (excluding Jena / java.lang types), depth-first,
	 * subtype first. Supertypes whose names cannot be resolved to either a scanned type or a JDK/Jena name are
	 * reported in the returned list so callers can skip the view with a diagnostic instead of guessing.
	 *
	 * @return [resolvedSupertypeSourceFnqsInDfsOrder, unresolvedSuperTypeNames]
	 */
	public ScanClosureResult scanClosure(ParsedType start) {
		List<String> resolved = new ArrayList<>();
		List<String> unresolved = new ArrayList<>();
		collectClosure(start.sourceFqn(), resolved, unresolved);
		return new ScanClosureResult(resolved, unresolved);
	}

	private void collectClosure(String sourceFqn, List<String> resolvedOut, List<String> unresolvedOut) {
		type(sourceFqn).ifPresent(t -> {
			for(String superName : t.superTypeNames()) {
				String raw = stripGenericPart(superName).trim();

				Optional<String> r = resolveForDeclaringUnit(t, raw);
				if(r.isEmpty()) {
					unresolvedOut.add("unresolvable supertype reference: " + superName);
					continue;
				}
				String fqn = r.get();
				if(isInScan(fqn)) {
					if(!fqn.equals(sourceFqn) && !resolvedOut.contains(fqn)) {
						resolvedOut.add(fqn);
						collectClosure(fqn, resolvedOut, unresolvedOut);
					}
					continue;
				}
				if(isJdkOrJena(fqn) || isJdkOrJena(raw)) {
					// JDK / Jena supertypes: their methods are provided natively by ResourceImpl (or need no
					// handling at all), so they contribute nothing we must mirror.
					continue;
				}
				// Any other external type could declare abstract view accessors we cannot inspect from source -
				// report it so the caller skips this view instead of emitting an incomplete implementation.
				unresolvedOut.add("supertype outside the scan (cannot inspect its members): " + superName);
			}
		});
	}

	private Optional<String> resolveForDeclaringUnit(ParsedType t, String raw) {
		SourceUnit u = unitsByPackage.get(t.packageName());
		return u == null
			? resolveTypeName(t.packageName(), raw)
			: resolveTypeName(u, raw);
	}

	private static boolean isJdkOrJena(String name) {
		return WELL_KNOWN.containsKey(name)
			|| name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("org.apache.jena.");
	}

	public record ScanClosureResult(List<String> supertypeSourceFnqs, List<String> unresolvedSuperTypeNames) {
	}

	/**
	 * Converts a dotted type name written within {@code packageName} into JVM binary form (nested segments joined
	 * with {@code $}, package dots preserved). Already-binary names pass through. Mirrors
	 * {@link ParsedType#toJvmName()} for arbitrary written names such as class-literal annotation values.
	 */
	public static String toJvmBinaryName(String packageName, String writtenDottedName) {
		String raw = stripGenericPart(writtenDottedName).trim();
		if(raw.indexOf('$') >= 0) {
			return raw; // already in binary form
		}
		String rel;
		if(packageName == null || packageName.isEmpty()) {
			rel = raw;
		} else if(raw.startsWith(packageName + ".")) {
			rel = raw.substring(packageName.length() + 1);
		} else {
			rel = raw; // simple or foreign-package name: the whole written form is relative to the package
		}
		String jvmRel = rel.replace('.', '$');
		return (packageName == null || packageName.isEmpty()) ? jvmRel : packageName + "." + jvmRel;
	}
}