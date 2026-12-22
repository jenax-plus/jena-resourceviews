package org.aksw.jena.resourceviews.codegen.parse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MarkerAnnotationExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;

/**
 * Parses Java source strings into {@link SourceUnit} models using JavaParser - syntax only, no symbol solving.
 */
public class JavaSourcesParser {

	/**
	 * Parses one compilation unit.
	 *
	 * @param fileNameHint used for error messages and diagnostics only (may be any descriptive string)
	 * @param source the complete Java source text
	 */
	public SourceUnit parse(String fileNameHint, String source) {
		CompilationUnit cu;
		try {
			cu = StaticJavaParser.parse(source);
		} catch(Exception e) {
			throw new IllegalArgumentException("Failed to parse " + fileNameHint + ": " + e.getMessage(), e);
		}

		String packageName = cu.getPackageDeclaration()
				.map(pd -> pd.getNameAsString())
				.orElse("");

		Map<String, String> singleTypeImports = new LinkedHashMap<>();
		List<String> starImports = new ArrayList<>();
		for(ImportDeclaration imp : cu.getImports()) {
			if(imp.isStatic()) {
				continue;
			}
			String name = imp.getNameAsString();
			if(imp.isAsterisk()) {
				starImports.add(name.endsWith(".*") ? name.substring(0, name.length() - 2) : name);
			} else {
				singleTypeImports.put(simpleTypeName(name), name);
			}
		}

		List<ParsedType> types = new ArrayList<>();
		for(TypeDeclaration<?> td : cu.getTypes()) {
			collectType(packageName, "", td, types);
		}

		return new SourceUnit(fileNameHint, packageName, singleTypeImports, starImports, types);
	}

	public List<SourceUnit> parseAll(Map<String, String> fileNameToSource) {
		List<SourceUnit> result = new ArrayList<>();
		for(var e : fileNameToSource.entrySet()) {
			result.add(parse(e.getKey(), e.getValue()));
		}
		return result;
	}

	private static String simpleTypeName(String fqn) {
		int dot = fqn.lastIndexOf('.');
		return dot < 0 ? fqn : fqn.substring(dot + 1);
	}

	/**
	 * @param namePrefix the written enclosing-type chain of this declaration within its compilation unit, e.g.
	 *        {@code ""} for top-level types or {@code "Outer"} for a nested one; empty for top level
	 */
	private void collectType(String packageName, String namePrefix, TypeDeclaration<?> td, List<ParsedType> out) {
		String ownName = namePrefix.isEmpty() ? td.getNameAsString() : namePrefix + "." + td.getNameAsString();
		String sourceFqn = packageName.isEmpty() ? ownName : packageName + "." + ownName;

		if(td instanceof ClassOrInterfaceDeclaration coid) {
			boolean isInterface = coid.isInterface();

			// For interfaces, all super interfaces appear in the extends clause; JavaParser's merged
			// ClassOrInterfaceDeclaration exposes them via getExtendedTypes / getImplementedTypes depending on
			// the shape. Collect both defensively and de-duplicate - a missing clause would break member merging.
			List<String> superNames = new ArrayList<>();
			addTypeNames(superNames, coid.getExtendedTypes());
			if(!isInterface) {
				addTypeNames(superNames, coid.getImplementedTypes());
			}
			superNames = superNames.stream().distinct().toList();

			List<ParsedMethod> methods = new ArrayList<>();
			for(MethodDeclaration m : coid.getMethods()) {
				methods.add(parseMethod(m));
			}

			out.add(new ParsedType(
					packageName,
					sourceFqn,
					td.getNameAsString(),
					isInterface,
					superNames,
					!coid.getTypeParameters().isEmpty(),
					methods,
					parseAnnotations(coid.getAnnotations())));
		}

		// Recurse into nested type declarations (classes, interfaces, enums, records) preserving the written chain
		for(var member : td.getMembers()) {
			if(member instanceof TypeDeclaration<?> nested) {
				collectType(packageName, ownName, nested, out);
			}
		}
	}

	private static void addTypeNames(List<String> into, NodeList<ClassOrInterfaceType> types) {
		for(ClassOrInterfaceType t : types) {
			into.add(t.asString());
		}
	}

	private ParsedMethod parseMethod(MethodDeclaration m) {
		TypeNameInfo returnType = TypeNameInfo.parse(m.getType().asString());

		List<TypeNameInfo> paramTypes = new ArrayList<>();
		List<String> paramNames = new ArrayList<>();
		for(var p : m.getParameters()) {
			paramTypes.add(TypeNameInfo.parse(p.getType().asString()));
			paramNames.add(p.getNameAsString());
		}

		return new ParsedMethod(
				m.getNameAsString(),
				returnType,
				paramTypes,
				paramNames,
				m.isDefault(),
				m.isStatic(),
				parseAnnotations(m.getAnnotations()));
	}

	private List<Ann> parseAnnotations(NodeList<AnnotationExpr> anns) {
		List<Ann> result = new ArrayList<>();
		for(AnnotationExpr a : anns) {
			result.add(parseAnnotation(a));
		}
		return result;
	}

	private Ann parseAnnotation(AnnotationExpr expr) {
		String name = simpleTypeName(expr.getNameAsString());
		Map<String, Object> members = new LinkedHashMap<>();

		if(expr instanceof MarkerAnnotationExpr) {
			// no members
		} else if(expr instanceof SingleMemberAnnotationExpr sma) {
			members.put("value", normalizeValue(sma.getMemberValue()));
		} else if(expr instanceof NormalAnnotationExpr nae) {
			for(MemberValuePair p : nae.getPairs()) {
				members.put(p.getNameAsString(), normalizeValue(p.getValue()));
			}
		}

		return new Ann(name, Map.copyOf(members));
	}

	private Object normalizeValue(Expression expr) {
		if(expr instanceof com.github.javaparser.ast.expr.StringLiteralExpr sle) {
			return sle.getValue();
		}
		if(expr instanceof ClassExpr ce) {
			return new ClassRef(ce.getType().asString());
		}
		if(expr instanceof ArrayInitializerExpr aie) {
			List<Object> items = new ArrayList<>();
			for(Expression e : aie.getValues()) {
				items.add(normalizeValue(e));
			}
			return items;
		}
		if(expr instanceof ArrayCreationExpr ace && ace.getInitializer().isPresent()) {
			List<Object> items = new ArrayList<>();
			for(Expression e : ace.getInitializer().get().getValues()) {
				items.add(normalizeValue(e));
			}
			return items;
		}
		if(expr instanceof AnnotationExpr nested) {
			return parseAnnotation(nested);
		}
		// Fallback: source text (boolean literals arrive as BooleanLiteralExpr, other expressions as written text)
		String s = expr.toString();
		if("true".equals(s)) {
			return Boolean.TRUE;
		}
		if("false".equals(s)) {
			return Boolean.FALSE;
		}
		return s;
	}
}