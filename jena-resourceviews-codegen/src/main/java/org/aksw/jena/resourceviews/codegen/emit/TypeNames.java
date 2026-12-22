package org.aksw.jena.resourceviews.codegen.emit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;

import org.aksw.jena.resourceviews.codegen.analyze.ViewScan;
import org.aksw.jena.resourceviews.codegen.parse.SourceUnit;
import org.aksw.jena.resourceviews.codegen.parse.TypeNameInfo;

/**
 * Converts type names <em>as written in the scanned sources</em> into JavaPoet {@link TypeName}s, resolving them
 * through the scan (imports, same package, well-known JDK names). This keeps generated signatures faithful to the
 * view's declared types while producing properly imported code.
 */
public final class TypeNames {

	private static final Map<String, TypeName> PRIMITIVES = Map.ofEntries(
		Map.entry("int", TypeName.INT),
		Map.entry("long", TypeName.LONG),
		Map.entry("boolean", TypeName.BOOLEAN),
		Map.entry("double", TypeName.DOUBLE),
		Map.entry("float", TypeName.FLOAT),
		Map.entry("short", TypeName.SHORT),
		Map.entry("byte", TypeName.BYTE),
		Map.entry("char", TypeName.CHAR)
	);

	private static final Map<String, String> BOXED = Map.of(
		"int", "Integer",
		"long", "Long",
		"boolean", "Boolean",
		"double", "Double",
		"float", "Float",
		"short", "Short",
		"byte", "Byte",
		"char", "Character"
	);

	private TypeNames() {
	}

	public static TypeName toTypeName(ViewScan scan, SourceUnit unit, String declaringPackageForFallback, TypeNameInfo info) {
		String text = info.asWritten().trim();

		if("void".equals(text)) {
			return TypeName.VOID;
		}
		if(PRIMITIVES.containsKey(text)) {
			return PRIMITIVES.get(text);
		}

		String raw = ViewScan.stripGenericPart(text);
		Optional<String> resolved = unit != null
			? scan.resolveTypeName(unit, raw)
			: scan.resolveTypeName(declaringPackageForFallback == null ? "" : declaringPackageForFallback, raw);

		if(resolved.isEmpty()) {
			throw new IllegalArgumentException("Cannot resolve type '" + text + "' for emission");
		}
		String fqn = resolved.get();
		if(PRIMITIVES.containsKey(fqn)) {
			return PRIMITIVES.get(fqn);
		}

		List<TypeNameInfo> args = info.typeArgs();
		if(args.isEmpty()) {
			return classNameFromFqn(fqn);
		}

		TypeName rawType = toTypeName(scan, unit, declaringPackageForFallback,
			new TypeNameInfo(fqn, fqn, List.of()));
		if(!(rawType instanceof ClassName)) {
			throw new IllegalArgumentException("Generic container must be a class type, got '" + text + "'");
		}
		List<TypeName> argTypes = new ArrayList<>();
		for(TypeNameInfo arg : args) {
			argTypes.add(toTypeName(scan, unit, declaringPackageForFallback, arg));
		}
		return ParameterizedTypeName.get((ClassName)rawType, argTypes.toArray(new TypeName[0]));
	}

	/**
	 * Builds a {@link ClassName} from a fully-qualified dotted name, splitting nested-class segments by the
	 * convention that class names start with an uppercase letter (package segments do not). Names without any
	 * uppercase segment use the last segment as simple name.
	 */
	public static ClassName classNameFromFqn(String fqn) {
		String[] segments = fqn.split("\\.");
		int firstClassSegment = -1;
		for(int i = 0; i < segments.length; ++i) {
			if(!segments[i].isEmpty() && Character.isUpperCase(segments[i].charAt(0))) {
				firstClassSegment = i;
				break;
			}
		}
		if(firstClassSegment < 0) {
			firstClassSegment = segments.length - 1;
		}
		String pkg = firstClassSegment == 0 ? "" : String.join(".", java.util.Arrays.copyOfRange(segments, 0, firstClassSegment));
		String[] chain = java.util.Arrays.copyOfRange(segments, firstClassSegment, segments.length);
		return pkg.isEmpty()
			? ClassName.get("", chain[0], java.util.Arrays.copyOfRange(chain, 1, chain.length))
			: ClassName.get(pkg, chain[0], java.util.Arrays.copyOfRange(chain, 1, chain.length));
	}

	public static boolean isPrimitiveText(String text) {
		String raw = ViewScan.stripGenericPart(text).trim();
		return PRIMITIVES.containsKey(raw);
	}

	/** The wrapper type name for a primitive's boxed counterpart; identity for non-primitives. */
	public static TypeName boxedOf(ViewScan scan, SourceUnit unit, String declaringPackageForFallback, TypeNameInfo info) {
		String text = info.asWritten().trim();
		if(BOXED.containsKey(text)) {
			return classNameFromFqn("java.lang." + BOXED.get(text));
		}
		return toTypeName(scan, unit, declaringPackageForFallback, info);
	}

	public static String boxedSimpleOrText(String text) {
		String raw = ViewScan.stripGenericPart(text).trim();
		return BOXED.getOrDefault(raw, raw);
	}
}