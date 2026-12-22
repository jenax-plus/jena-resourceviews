package org.aksw.jena.resourceviews.codegen.analyze;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.aksw.jena.resourceviews.codegen.parse.Ann;
import org.aksw.jena.resourceviews.codegen.parse.ParsedMethod;
import org.aksw.jena.resourceviews.codegen.parse.ParsedType;
import org.aksw.jena.resourceviews.codegen.parse.SourceUnit;
import org.aksw.jena.resourceviews.codegen.parse.TypeNameInfo;

/**
 * Decides, per {@code @ResourceView} type found in the scan, whether a plain-Java implementation can be generated
 * and - if so - what it must contain.
 *
 * <p>The classification mirrors {@code MapperProxyUtils.classifyMethod} and the proxy factory wiring so that
 * generated implementations behave like their proxied counterparts:</p>
 *
 * <ul>
 * <li>accessor kinds: scalar getter/setter, set-valued collection getter/setter (a {@code Set}/{@code Collection}/
 *     {@code Iterable} return or parameter);</li>
 * <li>per-property flags ({@code @IriType}, {@code @PolymorphicOnly}) are the OR over read and write method;</li>
 * <li>RDF paths come from {@code @Iri}/{@code @Iris}/{@code @IriNs}/{@code @IriNss} expanded with the prefix
 *     context; a property resolving to more than one distinct URI is rejected (the runtime's choice among several
 *     contributions is unspecified - last-wins over an unordered {@code getMethods()} walk);</li>
 * <li>everything v1 cannot mirror causes the WHOLE view to be skipped with a diagnostic, so such views keep working
 *     through the existing ByteBuddy proxy path: map accessors, list-valued accessors (rdf:list semantics deferred),
 *     dynamic collection getters ({@code Iterable<T> get(Class)}), {@code @Inverse}, {@code @HashId}/
 *     {@code @StringId} (method and class level), class-based views, mixed getter/setter item types, unpaired
 *     setters, abstract methods that classify to nothing or carry no path.</li>
 * </ul>
 */
public class ViewAnalyzer {

	private final ViewScan scan;
	private final PrefixContext prefixTemplate;

	public ViewAnalyzer(ViewScan scan, Map<String, String> prefixSeed) {
		this.scan = scan;
		this.prefixTemplate = new PrefixContext(prefixSeed);
	}

	/**
	 * Analyzes one candidate type. Returns a {@link ViewPlan}, or empty with the reasons appended to
	 * {@code problemsOut} when generation is not (yet) possible for this view.
	 */
	public Optional<ViewPlan> analyze(ParsedType viewType, List<String> problemsOut) {
		if(!viewType.isInterface()) {
			problemsOut.add("class-based resource views are not supported by code generation v1 - the type keeps using the runtime proxy path");
			return Optional.empty();
		}
		if(viewType.hasTypeParameters()) {
			problemsOut.add("generic resource view types are not supported (type parameters in accessor signatures cannot be mirrored)");
			return Optional.empty();
		}

		for(String banned : List.of("HashId", "StringId")) {
			if(!viewType.annotationsOf(banned).isEmpty()) {
				problemsOut.add("@@" + banned + " on the view type is not supported - the type keeps using the runtime proxy path");
				return Optional.empty();
			}
		}

		ViewScan.ScanClosureResult closure = scan.scanClosure(viewType);
		if(!closure.unresolvedSuperTypeNames().isEmpty()) {
			problemsOut.addAll(closure.unresolvedSuperTypeNames());
			return Optional.empty();
		}

		List<ParsedType> closureTypes = new ArrayList<>();
		java.util.Set<String> closureFqnSet = new java.util.LinkedHashSet<>();
		for(String fqn : closure.supertypeSourceFnqs()) {
			closureFqnSet.add(fqn);
			scan.type(fqn).ifPresent(closureTypes::add);
		}

		PrefixContext prefixes = new PrefixContext(prefixTemplate.getPrefixes());
		prefixes.applyViewAnnotations(viewType, closureTypes);

		MergedMethods merged = mergeMethods(viewType, closureTypes);

		List<PropertyDraft> drafts = draftProperties(merged, problemsOut);
		if(!problemsOut.isEmpty()) {
			return Optional.empty();
		}

		Map<String, PropertyPlan> plans = new LinkedHashMap<>();
		for(PropertyDraft d : drafts) {
			List<String> iris = expandPaths(d, prefixes, problemsOut);
			if(iris == null) {
				// problem recorded inside expandPaths
				return Optional.empty();
			}
			if(iris.isEmpty()) {
				if(d.read.isDefault() && d.write == null) {
					// The runtime keeps the default-method delegate for pathless classified defaults; a generated
					// class inherits it natively - equivalent, so nothing to plan here. (Abstract pathless
					// accessors were rejected during drafting already.)
					continue;
				}
				problemsOut.add("accessor " + d.read.method().name() + "() of property '" + d.beanName
					+ "' has no @Iri/@IriNs path - the runtime would leave it unmapped, generation refuses to guess");
				return Optional.empty();
			}
			if(iris.size() > 1) {
				problemsOut.add("property '" + d.beanName + "' resolves to multiple distinct RDF paths " + iris
					+ " - the runtime's choice among them is unspecified, so code generation refuses to guess");
				return Optional.empty();
			}

			boolean isIriType = hasAnn(d.read, "IriType") || (d.write != null && hasAnn(d.write, "IriType"));
			boolean polymorphicOnly = hasAnn(d.read, "PolymorphicOnly") || (d.write != null && hasAnn(d.write, "PolymorphicOnly"));
			boolean writeReturnsThis = d.write == null ? false : isFluentCompatible(d, viewType.sourceFqn(), closureFqnSet);

			plans.put(d.beanName, new PropertyPlan(
				d.beanName,
				iris.get(0),
				d.kind,
				d.read,
				d.write,
				isIriType,
				polymorphicOnly,
				writeReturnsThis));
		}

		if(plans.isEmpty()) {
			problemsOut.add("no generatable accessor found on the view");
			return Optional.empty();
		}

		String implSimpleName = viewType.simpleName() + "$$ResourceViewImpl";
		return Optional.of(new ViewPlan(
			viewType.packageName(),
			viewType.sourceFqn(),
			viewType.toJvmName(),
			implSimpleName,
			registrationTypes(viewType),
			List.copyOf(plans.values())));
	}

	/**
	 * The registration targets recorded for the generated implementation: always the view type itself first, then
	 * any additional types listed in {@code @ResourceView(value = {...})}, converted to JVM binary form. The core
	 * hook re-checks assignability at runtime (mirroring registerResourceClass), so a non-super-type listed here is
	 * skipped there with the same warning as the proxy path produces - nothing needs deciding at generate time.
	 */
	private List<String> registrationTypes(ParsedType viewType) {
		List<String> result = new ArrayList<>();
		result.add(viewType.toJvmName());

		Optional<Ann> rv = viewType.annotation("ResourceView");
		if(rv.isPresent()) {
			for(String written : rv.get().classListMember("value")) {
				String resolved = scan.resolveTypeName(scan.unitOf(viewType.sourceFqn()), written).orElse(written);
				String jvmName = ViewScan.toJvmBinaryName(viewType.packageName(), resolved);
				if(!result.contains(jvmName)) {
					result.add(jvmName);
				}
			}
		}
		return List.copyOf(result);
	}

	/**
	 * Mirror of the runtime's {@code isFluentCompatible = returnType.isAssignableFrom(clazz)} for write methods,
	 * evaluated at source level: fluent when the setter's declared return type is the view itself, one of its
	 * scanned supertypes, or {@code java.lang.Object}. Any other non-void return makes the runtime yield null.
	 */
	private boolean isFluentCompatible(PropertyDraft d, String viewSourceFqn, java.util.Set<String> closureFqnSet) {
		TypeNameInfo rt = d.write.method().returnType();
		String rRaw = ViewScan.stripGenericPart(rt.asWritten()).trim();
		if(rRaw.isEmpty() || "void".equals(rRaw)) {
			return false;
		}
		Optional<String> r = scan.resolveTypeName(scan.unitOf(d.write.declaringTypeSourceFqn()), rRaw);
		return r.map(rf -> rf.equals(viewSourceFqn) || closureFqnSet.contains(rf) || "java.lang.Object".equals(rf))
			.orElse(false);
	}

	// ---------------------------------------------------------------- method merging

	private record MergedMethods(List<MergedMethod> methods) {
	}

	private record MergedMethod(ParsedType declaringType, ParsedMethod method) {
	}

	/**
	 * Effective method list: this type's own declarations first, then scanned supertypes in DFS order. Duplicates
	 * by signature (name + parameter types as written) keep the most-derived occurrence - mirroring override
	 * semantics closely enough for source-level classification.
	 */
	private MergedMethods mergeMethods(ParsedType viewType, List<ParsedType> closureTypes) {
		List<MergedMethod> result = new ArrayList<>();
		List<String> seenSignatures = new ArrayList<>();

		addAll(viewType, result, seenSignatures);
		for(ParsedType t : closureTypes) {
			addAll(t, result, seenSignatures);
		}
		return new MergedMethods(result);
	}

	private static void addAll(ParsedType t, List<MergedMethod> into, List<String> seenSignatures) {
		for(ParsedMethod m : t.declaredMethods()) {
			String sig = m.signatureKey();
			if(!seenSignatures.contains(sig)) {
				seenSignatures.add(sig);
				into.add(new MergedMethod(t, m));
			}
		}
	}

	// ---------------------------------------------------------------- accessors & drafts

	public enum Kind { SCALAR, SET }

	/** One accessor as it will appear in the generated override. */
	public record AccessorSpec(ParsedMethod method, String declaringTypeSourceFqn) {

		public boolean isDefault() {
			return method.isDefault();
		}

		public boolean isGetter() {
			return method.paramTypes().isEmpty();
		}
	}

	private static final class PropertyDraft {
		final String beanName;
		Kind kind;
		AccessorSpec read;
		AccessorSpec write;

		PropertyDraft(String beanName) {
			this.beanName = beanName;
		}
	}

	private enum Classification { SCALAR_GETTER, SCALAR_SETTER, SET_GETTER, SET_SETTER, MAP, LIST, DYNAMIC }

	private List<PropertyDraft> draftProperties(MergedMethods merged, List<String> problemsOut) {
		Map<String, PropertyDraft> byBean = new LinkedHashMap<>();

		for(MergedMethod mm : merged.methods()) {
			ParsedMethod m = mm.method();
			if(m.isStatic()) {
				// Static interface methods cannot be instance view accessors; ignore for generation.
				continue;
			}

			Classification c = classify(mm);
			if(c == null) {
				if(!m.isDefault()) {
					problemsOut.add("method " + m.name() + "(...) on " + mm.declaringType().sourceFqn()
						+ " is abstract but does not classify as a supported accessor (scalar or set-valued collection)");
					return List.of();
				}
				// Unclassified default: inherited natively - equivalent to the runtime's delegate behavior.
				continue;
			}

			switch(c) {
			case MAP -> {
				problemsOut.add("map-valued accessor " + m.name() + "(...) is not supported by code generation v1");
				return List.of();
			}
			case LIST -> {
				problemsOut.add("list-valued accessor " + m.name() + "(...) is deferred in code generation v1 (rdf:list semantics)");
				return List.of();
			}
			case DYNAMIC -> {
				problemsOut.add("accessor " + m.name() + "(...) uses a dynamic collection shape (Class parameter) which code generation v1 does not mirror");
				return List.of();
			}
			default -> { /* SCALAR_GETTER, SCALAR_SETTER, SET_GETTER, SET_SETTER handled below */ }
			}

			if(hasAnn(mm, "Inverse") || hasAnn(mm, "HashId") || hasAnn(mm, "StringId")) {
				problemsOut.add("accessor " + m.name() + "(...) uses @Inverse/@HashId/@StringId which code generation v1 does not mirror");
				return List.of();
			}

			String bean = BeanNaming.deriveBeanPropertyName(m.name());
			PropertyDraft draft = byBean.computeIfAbsent(bean, PropertyDraft::new);
			boolean isRead = c == Classification.SCALAR_GETTER || c == Classification.SET_GETTER;
			Kind kind = (c == Classification.SCALAR_GETTER || c == Classification.SCALAR_SETTER) ? Kind.SCALAR : Kind.SET;

			if(isRead) {
				if(draft.read != null) {
					problemsOut.add("duplicate getter for property '" + bean + "'");
					return List.of();
				}
				draft.read = new AccessorSpec(m, mm.declaringType().sourceFqn());
				draft.kind = kind;
			} else {
				if(draft.write != null) {
					problemsOut.add("duplicate setter for property '" + bean + "'");
					return List.of();
				}
				draft.write = new AccessorSpec(m, mm.declaringType().sourceFqn());
				if(draft.kind == null) {
					draft.kind = kind;
				} else if(draft.kind != kind) {
					problemsOut.add("property '" + bean + "' mixes scalar and collection accessors");
					return List.of();
				}
			}
		}

		for(PropertyDraft d : byBean.values()) {
			if(d.read == null) {
				// The proxy pipeline wires write methods only inside the read-method branch - an unpaired setter is
				// unmapped there, and a generated class must still implement every abstract method. Skip whole view:
				// such views cannot work through the proxy path either, so nothing regresses.
				problemsOut.add("property '" + d.beanName + "' has a setter without a getter - not generatable (also unmapped in the proxy path)");
				return List.of();
			}
			if(d.write != null) {
				String itemTypeRead = soleItemTypeText(d.read);
				String itemTypeWrite = soleItemTypeText(d.write);
				if(itemTypeRead == null || !itemTypeRead.equals(itemTypeWrite)) {
					problemsOut.add("property '" + d.beanName + "' has mismatched read/write types (" + itemTypeRead + " vs " + itemTypeWrite
						+ ") - code generation v1 requires identical item/scalar types on getter and setter (the proxy path still handles mixed types)");
					return List.of();
				}
			}
		}
		return new ArrayList<>(byBean.values());
	}

	/** Mirrors MapperProxyUtils.classifyMethod's rule chain, restricted to what v1 can emit. */
	private Classification classify(MergedMethod mm) {
		ParsedMethod m = mm.method();
		TypeNameInfo ret = m.returnType();
		String retRaw = ViewScan.stripGenericPart(ret.asWritten());

		if("void".equals(retRaw) && m.paramTypes().isEmpty()) {
			return null; // void-returning no-arg method: not an accessor (void SETTERS are the norm and must pass through)
		}

		if(m.paramTypes().isEmpty()) {
			Optional<String> resolvedRet = scan.resolveTypeName(unitOf(mm), retRaw);
			if(resolvedRet.isEmpty()) {
				return null; // cannot resolve the return type - leave unclassifiable (diagnostic comes from caller)
			}
			if(scan.isMapType(resolvedRet.get())) {
				return Classification.MAP;
			}
			if(scan.isCollectionFamily(resolvedRet.get())) {
				if(scan.isListType(resolvedRet.get())) {
					return Classification.LIST;
				}
				List<TypeNameInfo> args = ret.typeArgs();
				if(args.size() != 1 || isWildcard(args.get(0))) {
					return null; // raw or wildcard-typed collections cannot be mirrored faithfully
				}
				return Classification.SET_GETTER;
			}
			return Classification.SCALAR_GETTER;
		}

		if(m.paramTypes().size() == 1) {
			TypeNameInfo param = m.paramTypes().get(0);
			String paramRaw = ViewScan.stripGenericPart(param.asWritten());
			Optional<String> resolvedParam = scan.resolveTypeName(unitOf(mm), paramRaw);
			if(isClassType(resolvedParam, paramRaw)) {
				return Classification.DYNAMIC; // e.g. Iterable<T> get(Class<T>) - dynamic collection getter
			}
			if(resolvedParam.isEmpty()) {
				return null;
			}
			if(scan.isCollectionFamily(resolvedParam.get())) {
				if(scan.isListType(resolvedParam.get())) {
					return Classification.LIST;
				}
				List<TypeNameInfo> args = param.typeArgs();
				if(args.size() != 1 || isWildcard(args.get(0))) {
					return null;
				}
				return Classification.SET_SETTER;
			}
			return Classification.SCALAR_SETTER;
		}

		return null; // multi-arg methods are never view accessors
	}

	private static boolean isClassType(Optional<String> resolved, String raw) {
		String fqn = resolved.orElse(raw);
		return "java.lang.Class".equals(fqn);
	}

	private static boolean isWildcard(TypeNameInfo t) {
		return t.asWritten().contains("?");
	}

	private SourceUnit unitOf(MergedMethod mm) {
		return scan.unitOf(mm.declaringType().sourceFqn());
	}

	private static boolean hasAnn(MergedMethod mm, String simpleName) {
		return mm.method().hasAnnotation(simpleName);
	}

	private static boolean hasAnn(AccessorSpec a, String simpleName) {
		return a.method().hasAnnotation(simpleName);
	}

	private static String rawTypeText(AccessorSpec a) {
		if(a.isGetter()) {
			return ViewScan.stripGenericPart(a.method().returnType().asWritten());
		}
		return ViewScan.stripGenericPart(a.method().paramTypes().get(0).asWritten());
	}

	/** The single item/scalar type text: generic argument for collection accessors, raw name otherwise. */
	private static String soleItemTypeText(AccessorSpec a) {
		TypeNameInfo t = a.isGetter() ? a.method().returnType() : a.method().paramTypes().get(0);
		List<TypeNameInfo> args = t.typeArgs();
		return args.size() == 1 ? ViewScan.stripGenericPart(args.get(0).asWritten()) : rawTypeText(a);
	}

	// ---------------------------------------------------------------- path expansion

	/**
	 * Expands the RDF paths contributed by a draft's accessors. Returns:
	 * empty list = no path (handled per default/abstract rule by caller); non-empty = distinct expanded URIs;
	 * {@code null} with a problem recorded = expansion failed (e.g. undefined @IriNs prefix).
	 */
	private List<String> expandPaths(PropertyDraft d, PrefixContext prefixes, List<String> problemsOut) {
		LinkedHashSet<String> result = new LinkedHashSet<>();

		for(AccessorSpec a : accessorsOf(d)) {
			String localName = BeanNaming.deriveBeanPropertyName(a.method().name());
			for(Ann ann : a.method().annotations()) {
				switch(ann.simpleName()) {
				case "Iri" -> result.add(prefixes.expandIri(ann.stringMember("value").orElse("")));
				case "Iris" -> {
					for(Ann inner : ann.annListMember("value")) {
						result.add(prefixes.expandIri(inner.stringMember("value").orElse("")));
					}
				}
				case "IriNs", "IriNss" -> {
					if(!expandNamespaceAnnotation(ann, a.method().annotations(), localName, prefixes, result, problemsOut)) {
						return null;
					}
				}
				default -> { /* other annotations do not contribute paths */ }
				}
			}
		}

		if(result.contains("")) {
			result.remove("");
			problemsOut.add("property '" + d.beanName + "' carries an @Iri/@IriNs annotation without a usable value");
			return null;
		}
		return List.copyOf(result);
	}

	private boolean expandNamespaceAnnotation(Ann ann, List<Ann> allAnnotations, String localName, PrefixContext prefixes,
			LinkedHashSet<String> into, List<String> problemsOut) {
		List<Ann> elements = ann.simpleName().equals("IriNs")
			? List.of(ann)
			: ann.annListMember("value");

		for(Ann element : elements) {
			String ns = element.stringMember("value").orElse("");
			if(ns.isEmpty()) {
				problemsOut.add("@" + ann.simpleName() + " on a property accessor has no usable value (property '" + localName + "')");
				return false;
			}
			if(ns.contains(":")) {
				// Namespace URI (or already-qualified form) - used verbatim, matching AnnotationUtils.deriveIrisFromMethod
				into.add(ns + localName);
				continue;
			}
			String uri = prefixes.getPrefixUri(ns);
			if(uri == null) {
				problemsOut.add("Undefined prefix '" + ns + "' for @" + ann.simpleName()
					+ " on accessor-derived property '" + localName + "' - register it via @Namespace or the plugin's prefix seed");
				return false;
			}
			into.add(uri + localName);
		}
		return true;
	}

	private static List<AccessorSpec> accessorsOf(PropertyDraft d) {
		List<AccessorSpec> result = new ArrayList<>(2);
		result.add(d.read);
		if(d.write != null) {
			result.add(d.write);
		}
		return result;
	}

	// ---------------------------------------------------------------- plans

	public record ViewPlan(
		String packageName,
		String viewSourceFqn,
		String viewJvmName,
		String implSimpleName,
		/** JVM binary names to register the generated implementation under: the view itself first. */
		List<String> registrationTypes,
		List<PropertyPlan> properties) {
	}

	public record PropertyPlan(
		String beanName,
		String pathUri,
		Kind kind,
		AccessorSpec read,
		AccessorSpec write,
		boolean isIriType,
		boolean polymorphicOnly,
		/** Whether a declared non-void setter must return {@code this} (runtime's fluent-compatible case). */
		boolean writeReturnsThis) {
	}
}