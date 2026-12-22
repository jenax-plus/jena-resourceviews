package org.aksw.jena.resourceviews.codegen.emit;

import static javax.lang.model.element.Modifier.PUBLIC;

import java.util.List;

import com.palantir.javapoet.AnnotationSpec;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;

import org.aksw.jena.resourceviews.codegen.analyze.BeanNaming;
import org.aksw.jena.resourceviews.codegen.analyze.ViewAnalyzer.AccessorSpec;
import org.aksw.jena.resourceviews.codegen.analyze.ViewAnalyzer.Kind;
import org.aksw.jena.resourceviews.codegen.analyze.ViewAnalyzer.PropertyPlan;
import org.aksw.jena.resourceviews.codegen.analyze.ViewAnalyzer.ViewPlan;
import org.aksw.jena.resourceviews.codegen.analyze.ViewScan;
import org.aksw.jena.resourceviews.codegen.parse.ParsedMethod;
import org.aksw.jena.resourceviews.codegen.parse.SourceUnit;
import org.aksw.jena.resourceviews.codegen.parse.TypeNameInfo;

/**
 * Emits the plain-Java implementation of a {@link ViewPlan}: a public class in the view's package, extending
 * Jena's {@code ResourceImpl} and implementing the view interface, with one override per planned property.
 *
 * <p>The emitted method bodies mirror the runtime proxy wiring of {@code MapperProxyUtils} statement for
 * statement so both paths behave identically:</p>
 *
 * <ul>
 * <li>a fresh converting set view is composed per call from {@code SetFromPropertyValues} (raw RDF values) over
 *     {@code MutableCollectionViews.filteringSet} and {@code ConvertingCollection}/@code SetFromCollection}
 *     (Java-typed view);</li>
 * <li>the converter is either the URI-string variant ({@code @IriType} on a String item type) or an
 *     {@code RDFNodeMappers.from(itemType, TypeMapper.getInstance(), JenaPluginUtils.getTypeDecider(), ...)}
 *     mapper - identical arguments to the runtime's factories;</li>
 * <li>scalar getters yield the set view's first element or null; scalar setters copy RDFNode arguments into this
 *     model ({@code applyInModelIfApplicable}) then clear + add on a fresh live view;</li>
 * <li>collection setters snapshot their argument, call the read accessor, and clear + addAll on that live view;
 *     fluent-compatible setters return {@code this}, others yield null exactly like the proxy does.</li>
 * </ul>
 */
public class ResourceViewImplEmitter {

	// Jena types used in generated code
	private static final ClassName RESOURCE_IMPL = ClassName.get("org.apache.jena.rdf.model.impl", "ResourceImpl");
	private static final ClassName NODE = ClassName.get("org.apache.jena.graph", "Node");
	private static final ClassName ENH_GRAPH = ClassName.get("org.apache.jena.enhanced", "EnhGraph");
	private static final ClassName PROPERTY = ClassName.get("org.apache.jena.rdf.model", "Property");
	private static final ClassName RESOURCE_FACTORY = ClassName.get("org.apache.jena.rdf.model", "ResourceFactory");
	private static final ClassName RDF_NODE = ClassName.get("org.apache.jena.rdf.model", "RDFNode");
	private static final ClassName TYPE_MAPPER = ClassName.get("org.apache.jena.datatypes", "TypeMapper");

	// Core touchpoint: the globally registered TypeDecider (the same instance the runtime scan fills)
	private static final ClassName JENA_PLUGIN_UTILS = ClassName.get("org.aksw.jenax.reprogen.core", "JenaPluginUtils");

	// Collections module API the generated views are composed from
	private static final ClassName SET_FROM_PROPERTY_VALUES =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "SetFromPropertyValues");
	private static final ClassName CONVERTER = ClassName.get("com.google.common.base", "Converter");
	private static final ClassName CONVERTER_FROM_NODE_MAPPER_AND_MODEL =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "ConverterFromNodeMapperAndModel");
	private static final ClassName CONVERTER_FROM_NODE_MAPPER =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "ConverterFromNodeMapper");
	private static final ClassName CONVERTER_FROM_RDFNODE_MAPPER =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "ConverterFromRDFNodeMapper");
	private static final ClassName RDF_NODE_MAPPERS =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "RDFNodeMappers");
	private static final ClassName NODE_MAPPERS =
		ClassName.get("org.aksw.jena.resourceviews.collections.model", "NodeMappers");
	private static final ClassName MUTABLE_COLLECTION_VIEWS =
		ClassName.get("org.aksw.jena.resourceviews.util.collections", "MutableCollectionViews");
	private static final ClassName CONVERTING_COLLECTION =
		ClassName.get("org.aksw.jena.resourceviews.util.collections", "ConvertingCollection");
	private static final ClassName SET_FROM_COLLECTION =
		ClassName.get("org.aksw.jena.resourceviews.util.collections.sets", "SetFromCollection");

	// java.* types
	private static final ClassName LIST = ClassName.get("java.util", "List");
	private static final ClassName ARRAY_LIST = ClassName.get("java.util", "ArrayList");
	private static final ClassName COLLECTION = ClassName.get("java.util", "Collection");
	private static final ClassName ITERATOR = ClassName.get("java.util", "Iterator");

	/** The generated class name suffix is defined by ViewAnalyzer's impl naming (kept in one place there). */

	/**
	 * Renders the complete compilation unit source for one plan. Throws when a type cannot be resolved to an
	 * emittable form - callers treat that as a skip-with-diagnostic, never as partial output.
	 */
	public String emit(ViewPlan plan, ViewScan scan) {
		ClassName viewInterface = TypeNames.classNameFromFqn(plan.viewSourceFqn());

		TypeSpec.Builder type = TypeSpec.classBuilder(plan.implSimpleName())
			.addModifiers(PUBLIC)
			.addJavadoc("Generated resource view implementation - do not edit.\n"
				+ "Implements the {@code @ResourceView} interface {@code $L} by composing the\n"
				+ "jena-resourceviews-collections primitives; equivalent to the runtime ByteBuddy path.",
				plan.viewJvmName())
			.superclass(RESOURCE_IMPL)
			.addSuperinterface(viewInterface);

		type.addMethod(constructor());

		for(PropertyPlan prop : plan.properties()) {
			type.addMethod(readMethod(prop, scan));
			if(prop.write() != null) {
				type.addMethod(writeMethod(prop, scan));
			}
		}

		return JavaFile.builder(plan.packageName(), type.build())
			.skipJavaLangImports(true)
			.build().toString();
	}

	private MethodSpec constructor() {
		return MethodSpec.constructorBuilder()
			.addModifiers(PUBLIC)
			.addParameter(NODE, "node")
			.addParameter(ENH_GRAPH, "graph")
			.addStatement("super(node, graph)")
			.build();
	}

	// ---------------------------------------------------------------- read methods

	private MethodSpec readMethod(PropertyPlan prop, ViewScan scan) {
		AccessorSpec read = prop.read();
		TypeNameInfo retInfo = read.method().returnType();
		TypeName declaredReturn = toTypeName(scan, read, retInfo);

		MethodSpec.Builder m = MethodSpec.methodBuilder(read.method().name())
			.addAnnotation(AnnotationSpec.builder(Override.class).build())
			.addModifiers(PUBLIC)
			.returns(declaredReturn);

		String sfx = suffix(prop);
		addViewPreamble(m, prop, scan, read, sfx);

		if(prop.kind() == Kind.SET) {
			m.addStatement("return view_$L", sfx);
		} else {
			TypeName itemType = boxedItemType(scan, read, prop);
			m.addStatement("$T it = view_$L.iterator()", ParameterizedTypeName.get(ITERATOR, itemType), sfx);
			m.addStatement("return it.hasNext() ? it.next() : null");
		}
		return m.build();
	}

	// ---------------------------------------------------------------- write methods

	private MethodSpec writeMethod(PropertyPlan prop, ViewScan scan) {
		AccessorSpec write = prop.write();
		ParsedMethod wm = write.method();
		TypeNameInfo paramInfo = wm.paramTypes().get(0);
		TypeName declaredParam = toTypeName(scan, write, paramInfo);

		MethodSpec.Builder m = MethodSpec.methodBuilder(wm.name())
			.addAnnotation(AnnotationSpec.builder(Override.class).build())
			.addModifiers(PUBLIC)
			.returns(toTypeName(scan, write, wm.returnType()))
			.addParameter(declaredParam, sourceParamName(write));

		String sfx = suffix(prop);

		if(prop.kind() == Kind.SET) {
			addSetWriteBody(m, prop, scan, sfx);
		} else {
			m.addAnnotation(AnnotationSpec.builder(SuppressWarnings.class)
				.addMember("value", "$S", "unchecked")
				.build());
			addScalarWriteBody(m, prop, scan, write, sfx);
		}

		return m.build();
	}

	/**
	 * Collection setter: snapshot the argument (the runtime copies to a List before touching the model), then
	 * clear + addAll on the live view obtained from the read accessor - exactly the proxy's write implementation.
	 */
	private void addSetWriteBody(MethodSpec.Builder m, PropertyPlan prop, ViewScan scan, String sfx) {
		TypeName itemType = boxedItemType(scan, prop.read(), prop);

		m.addStatement("$T copy = new $T<>($L)", ParameterizedTypeName.get(LIST, itemType), ARRAY_LIST,
			sourceParamName(prop.write()));
		m.addStatement("$T view = ($T) this.$L()", ParameterizedTypeName.get(COLLECTION, itemType),
			ParameterizedTypeName.get(COLLECTION, itemType), prop.read().method().name());
		m.addStatement("view.clear()");
		m.addStatement("view.addAll(copy)");
		addWriteReturn(m, prop);
	}

	/**
	 * Scalar setter: build a fresh live view (the runtime creates one per call inside the setter op), copy RDFNode
	 * arguments into this model ({@code applyInModelIfApplicable}), then clear + add - exactly the proxy's write
	 * implementation.
	 */
	private void addScalarWriteBody(MethodSpec.Builder m, PropertyPlan prop, ViewScan scan, AccessorSpec write, String sfx) {
		addViewPreamble(m, prop, scan, write, sfx);

		String param = sourceParamName(write);
		boolean inModelApplicable = isInModelApplicable(prop, scan, write);

		if(inModelApplicable) {
			m.addStatement("java.lang.Object o = $L instanceof $T ? (($T)$L).inModel(this.getModel()) : $L",
				param, RDF_NODE, RDF_NODE, param, param);
		}
		m.addStatement("view_$L.clear()", sfx);
		if(inModelApplicable) {
			TypeName itemType = boxedItemType(scan, write, prop);
			m.addStatement("view_$L.add(($T)o)", sfx, itemType);
		} else {
			// Item type can never be an RDFNode - the argument passes through unchanged (same object identity
			// semantics as applyInModelIfApplicable's else branch).
			m.addStatement("view_$L.add($L)", sfx, param);
		}
		addWriteReturn(m, prop);
	}

	private void addWriteReturn(MethodSpec.Builder m, PropertyPlan prop) {
		TypeNameInfo rt = prop.write().method().returnType();
		String rRaw = ViewScan.stripGenericPart(rt.asWritten()).trim();
		if(rRaw.isEmpty() || "void".equals(rRaw)) {
			// strict void setter - nothing to return
		} else if(prop.writeReturnsThis()) {
			m.addStatement("return this");
		} else {
			// The runtime's proxy yields null for non-fluent-compatible write methods.
			m.addStatement("return null");
		}
	}

	// ---------------------------------------------------------------- shared view composition

	/**
	 * Emits the statements composing the live converting set view into locals named after {@code sfx}:
	 * {@code p_sfx}, {@code backend_sfx}, {@code conv_sfx}, {@code rawView_sfx}, {@code converted_sfx},
	 * {@code view_sfx}. Mirrors MapperProxyUtils.viewAsSet + createViewBundleFromSetAndConverter.
	 */
	private void addViewPreamble(MethodSpec.Builder m, PropertyPlan prop, ViewScan scan, AccessorSpec contextAccessor, String sfx) {
		m.addStatement("$T p_$L = $T.createProperty($S)", PROPERTY, sfx, RESOURCE_FACTORY, prop.pathUri());

		TypeName rdfNodeSet = ParameterizedTypeName.get(SET_FROM_PROPERTY_VALUES, RDF_NODE);
		m.addStatement("$T backend_$L = new $T<>(this, p_$L, true, $T.class)",
			rdfNodeSet, sfx, SET_FROM_PROPERTY_VALUES, sfx, RDF_NODE);

		TypeName converterType = converterType(prop, scan, contextAccessor);
		m.addStatement("$T conv_$L = $L", converterType, sfx, converterExpression(prop, scan, contextAccessor));

		TypeName rawViewType = ParameterizedTypeName.get(ClassName.get("java.util", "Set"), RDF_NODE);
		m.addStatement("$T rawView_$L = $T.filteringSet(backend_$L, conv_$L)",
			rawViewType, sfx, MUTABLE_COLLECTION_VIEWS, sfx, sfx);

		TypeName itemType = boxedItemType(scan, contextAccessor, prop);
		TypeName convertingType = ParameterizedTypeName.get(CONVERTING_COLLECTION,
			itemType, RDF_NODE, rawViewType);
		m.addStatement("$T converted_$L = new $T<>(rawView_$L, conv_$L)",
			convertingType, sfx, CONVERTING_COLLECTION, sfx, sfx);

		TypeName viewType = ParameterizedTypeName.get(ClassName.get("java.util", "Set"), itemType);
		m.addStatement("$T view_$L = new $T<>(converted_$L)", viewType, sfx, SET_FROM_COLLECTION, sfx);
	}

	private com.palantir.javapoet.CodeBlock converterExpression(PropertyPlan prop, ViewScan scan, AccessorSpec contextAccessor) {
		String itemFqn = itemTypeFqn(scan, contextAccessor, prop);
		if(prop.isIriType() && "java.lang.String".equals(itemFqn)) {
			// @IriType on a String item: URI strings via NodeMappers.uriString (viewAsSet's first branch)
			return com.palantir.javapoet.CodeBlock.of("new $T<>(this.getModel(), $T.class, new $T<>($T.uriString))",
				CONVERTER_FROM_NODE_MAPPER_AND_MODEL, RDF_NODE, CONVERTER_FROM_NODE_MAPPER, NODE_MAPPERS);
		}
		TypeName itemType = boxedItemType(scan, contextAccessor, prop);
		return com.palantir.javapoet.CodeBlock.of(
			"new $T<>($T.from($T.class, $T.getInstance(), $T.getTypeDecider(), $L, false))",
			CONVERTER_FROM_RDFNODE_MAPPER, RDF_NODE_MAPPERS, itemType, TYPE_MAPPER, JENA_PLUGIN_UTILS,
			prop.polymorphicOnly());
	}

	private TypeName converterType(PropertyPlan prop, ViewScan scan, AccessorSpec contextAccessor) {
		String itemFqn = itemTypeFqn(scan, contextAccessor, prop);
		TypeName itemType = boxedItemType(scan, contextAccessor, prop);
		if(prop.isIriType() && "java.lang.String".equals(itemFqn)) {
			return ParameterizedTypeName.get(CONVERTER, RDF_NODE, ClassName.get("java.lang", "String"));
		}
		return ParameterizedTypeName.get(CONVERTER, RDF_NODE, itemType);
	}

	// ---------------------------------------------------------------- type helpers

	private TypeName toTypeName(ViewScan scan, AccessorSpec accessor, TypeNameInfo info) {
		return TypeNames.toTypeName(scan, unitOf(scan, accessor), null, info);
	}

	/** The boxed reference type of the property's item/scalar type (primitives map to their wrapper). */
	private TypeName boxedItemType(ViewScan scan, AccessorSpec contextAccessor, PropertyPlan prop) {
		return TypeNames.boxedOf(scan, unitOf(scan, contextAccessor), null, itemTypeInfo(prop, contextAccessor));
	}

	/** The item/scalar type as written: sole generic argument for collections, raw name otherwise. */
	private static TypeNameInfo itemTypeInfo(PropertyPlan prop, AccessorSpec contextAccessor) {
		if(prop.kind() == Kind.SET) {
			return soleTypeArgOf(contextAccessor);
		}
		TypeNameInfo full = contextAccessor.isGetter()
			? contextAccessor.method().returnType()
			: contextAccessor.method().paramTypes().get(0);
		String rawText = ViewScan.stripGenericPart(full.asWritten()).trim();
		return TypeNameInfo.parse(rawText);
	}

	private static TypeNameInfo soleTypeArgOf(AccessorSpec accessor) {
		TypeNameInfo full = accessor.isGetter()
			? accessor.method().returnType()
			: accessor.method().paramTypes().get(0);
		return full.soleTypeArg()
			.orElseThrow(() -> new IllegalArgumentException(
				"collection accessor " + accessor.method().name() + "() lost its type argument - cannot emit"));
	}

	/** The resolved FQN of the item/scalar type, or null when unresolvable (drives variant / inModel decisions). */
	private static String itemTypeFqn(ViewScan scan, AccessorSpec contextAccessor, PropertyPlan prop) {
		String text = soleItemTypeText(prop, contextAccessor);
		return scan.resolveTypeName(unitOf(scan, contextAccessor), text).orElse(null);
	}

	private static String soleItemTypeText(PropertyPlan prop, AccessorSpec contextAccessor) {
		TypeNameInfo full = contextAccessor.isGetter()
			? contextAccessor.method().returnType()
			: contextAccessor.method().paramTypes().get(0);
		if(prop.kind() == Kind.SET) {
			return full.soleTypeArg()
				.map(a -> ViewScan.stripGenericPart(a.asWritten()).trim())
				.orElseGet(() -> ViewScan.stripGenericPart(full.asWritten()).trim());
		}
		return ViewScan.stripGenericPart(full.asWritten()).trim();
	}

	/**
	 * Whether the scalar setter needs the runtime's {@code applyInModelIfApplicable} copy step: only when the item
	 * type could actually hold an RDFNode instance - Jena types, scanned project types, or Object. JDK value types
	 * (String, wrappers, util/math collections) can never be RDFNodes; skipping the check there keeps the emitted
	 * code free of provably-dead instanceof tests.
	 */
	private static boolean isInModelApplicable(PropertyPlan prop, ViewScan scan, AccessorSpec contextAccessor) {
		String fqn = itemTypeFqn(scan, contextAccessor, prop);
		if(fqn == null) {
			return false;
		}
		return fqn.startsWith("org.apache.jena.") || "java.lang.Object".equals(fqn) || scan.isInScan(fqn);
	}

	private static SourceUnit unitOf(ViewScan scan, AccessorSpec accessor) {
		return scan.unitOf(accessor.declaringTypeSourceFqn());
	}

	private static String sourceParamName(AccessorSpec write) {
		List<String> names = write.method().paramNames();
		return names.isEmpty() ? "value" : names.get(0);
	}

	/** A safe local-variable suffix for the bean property. */
	private static String suffix(PropertyPlan prop) {
		return BeanNaming.toIdentifierFragment(prop.beanName());
	}
}