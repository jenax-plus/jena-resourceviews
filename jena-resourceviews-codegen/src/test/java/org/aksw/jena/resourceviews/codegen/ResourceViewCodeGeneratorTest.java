package org.aksw.jena.resourceviews.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Generator tests: analysis and skip rules, plus an end-to-end check that emitted sources compile with a real
 * javac (together with their view interfaces) and behave correctly when run against a Jena model - the same
 * observable behavior the runtime ByteBuddy proxy path produces.
 */
class ResourceViewCodeGeneratorTest {

	private static final String EX = "http://example.org/";

	private static final Map<String, String> SEED = Map.of("ex", EX);

	@BeforeAll
	static void initJena() {
		// Ensures Jena's subsystems (datatypes etc.) are initialized before generated code runs.
		org.apache.jena.sys.JenaSystem.init();
	}

	private ResourceViewCodeGenerator generator() {
		return new ResourceViewCodeGenerator(SEED);
	}

	private static ResourceViewCodeGenerator.SourceFile src(String name, String body) {
		return new ResourceViewCodeGenerator.SourceFile(name, body);
	}

	// ---------------------------------------------------------------- happy path: analysis + emission shape

	@Test
	void scalarAndCollectionPropertiesGenerateImpl() {
		String source = """
			package test.views;
			import java.util.Set;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Person extends Resource {
				@Iri("ex:name") String getName();
				void setName(String name);
				@Iri("ex:nicknames") Set<String> getNicknames();
				void setNicknames(Set<String> nicknames);
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Person.java", source)));

		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		assertTrue(result.skipped().isEmpty());
		ResourceViewCodeGenerator.GeneratedView gv = result.generated().get(0);
		assertEquals("test.views.Person", gv.viewJvmName());
		assertEquals("test.views.Person$$ResourceViewImpl", gv.implJvmName());
		assertEquals(List.of("test.views.Person"), gv.registrationTypes());

		String code = gv.sourceCode();
		assertTrue(code.contains("extends ResourceImpl"), code);
		assertTrue(code.contains("implements Person"), code);
		assertTrue(code.contains("public Person$$ResourceViewImpl(Node node, EnhGraph graph)"), code);
		assertTrue(code.contains(EX + "name"), code);
		assertTrue(code.contains(EX + "nicknames"), code);

		List<String> index = result.indexLines();
		assertEquals(1, index.size());
		assertEquals("test.views.Person test.views.Person$$ResourceViewImpl test.views.Person", index.get(0));
	}

	@Test
	void iriTypeUsesUriStringConverter() {
		String source = """
			package test.views;
			import java.util.Set;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.IriType;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Club extends Resource {
				@Iri("ex:members") @IriType Set<String> getMembers();
				void setMembers(Set<String> members);
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Club.java", source)));
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		String code = result.generated().get(0).sourceCode();
		assertTrue(code.contains("NodeMappers.uriString"), code);
		assertTrue(code.contains("ConverterFromNodeMapperAndModel"), code);
	}

	@Test
	void resourceItemTypeGoesThroughRdfNodeMappers() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Shipwreck extends Resource {
				@Iri("ex:captain") Captain getCaptain();
				void setCaptain(Captain c);
			}

			interface Captain extends Resource {
				@Iri("ex:rank") String getRank();
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Shipwreck.java", source)));
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		String code = result.generated().get(0).sourceCode();
		assertTrue(code.contains("RDFNodeMappers.from(Captain.class"), code);
		assertTrue(code.contains("JenaPluginUtils.getTypeDecider()"), code);
	}

	@Test
	void nestedViewTypesResolveWithinTheirUnit() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Outer extends Resource {
				@Iri("ex:inner") Inner getInner();
				void setInner(Inner i);

				interface Inner extends Resource {
					@Iri("ex:title") String getTitle();
				}
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Outer.java", source)));
		// Only Outer carries @ResourceView - the nested Inner is just its item type here.
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		String outerCode = result.generated().stream()
			.filter(gv -> gv.implJvmName().equals("test.views.Outer$$ResourceViewImpl"))
			.map(ResourceViewCodeGenerator.GeneratedView::sourceCode)
			.findFirst().orElseThrow();
		// The nested type is referenced through its enclosing chain
		assertTrue(outerCode.contains("Outer.Inner"), outerCode);
	}

	@Test
	void prefixesInheritFromSupertypeAndIriNsExpands() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.IriNs;
			import org.aksw.jenax.annotation.reprogen.Namespace;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@Namespace(prefix = "base", value = "http://based.org/ns#")
			interface Based extends Resource {
			}

			@ResourceView
			interface Doc extends Based {
				@IriNs("base") String getTitle();
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Doc.java", source)));
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		assertTrue(result.generated().get(0).sourceCode().contains("http://based.org/ns#title"));
	}

	@Test
	void fluentSetterReturnsThis() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Builder extends Resource {
				@Iri("ex:name") String getName();
				Builder setName(String name);
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Builder.java", source)));
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());
		assertTrue(result.generated().get(0).sourceCode().contains("return this"));
	}

	// ---------------------------------------------------------------- skip rules

	@Test
	void mapAccessorSkipsWholeView() {
		String source = """
			package test.views;
			import java.util.Map;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Tagged extends Resource {
				@Iri("ex:tags") Map<String, String> getTags();
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Tagged.java", source)));
		assertTrue(result.generated().isEmpty());
		assertEquals(1, result.skipped().size());
		assertTrue(result.skipped().get(0).reasons().stream().anyMatch(r -> r.contains("map")),
			result.skipped().toString());
	}

	@Test
	void listAccessorSkipsWholeView() {
		String source = """
			package test.views;
			import java.util.List;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Ordered extends Resource {
				@Iri("ex:steps") List<String> getSteps();
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Ordered.java", source)));
		assertTrue(result.generated().isEmpty());
		assertTrue(result.skipped().get(0).reasons().stream().anyMatch(r -> r.contains("list")));
	}

	@Test
	void dynamicCollectionGetterSkips() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Dyn extends Resource {
				@Iri("ex:items") <T> java.util.Iterable<T> getItems(Class<T> clazz);
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Dyn.java", source)));
		assertTrue(result.generated().isEmpty());
		assertTrue(result.skipped().get(0).reasons().stream().anyMatch(r -> r.contains("dynamic") || r.contains("abstract")),
			result.skipped().toString());
	}

	@Test
	void inverseAndHashIdSkip() {
		String inv = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.Inverse;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Invy extends Resource {
				@Iri("ex:owner") @Inverse Resource getHome();
			}
			""";
		ResourceViewCodeGenerator.GenerationResult r1 = generator().generate(List.of(src("Invy.java", inv)));
		assertTrue(r1.generated().isEmpty());

		String hid = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.HashId;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@HashId
			@ResourceView
			interface Hashy extends Resource {
			}
			""";
		ResourceViewCodeGenerator.GenerationResult r2 = generator().generate(List.of(src("Hashy.java", hid)));
		assertTrue(r2.generated().isEmpty());
		assertTrue(r2.skipped().get(0).reasons().stream().anyMatch(x -> x.contains("HashId")));
	}

	@Test
	void undefinedIriNsPrefixSkips() {
		String source = """
			package test.views;
			import org.aksw.jenax.annotation.reprogen.IriNs;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Nowhere extends Resource {
				@IriNs("nope") String getTitle();
			}
			""";

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(List.of(src("Nowhere.java", source)));
		assertTrue(result.generated().isEmpty());
		assertTrue(result.skipped().get(0).reasons().stream().anyMatch(r -> r.contains("Undefined prefix")));
	}

	// ---------------------------------------------------------------- end-to-end: compile emitted code, run it

	@Test
	void generatedImplementationCompilesAndBehaves(@TempDir Path tmp) throws Exception {
		List<ResourceViewCodeGenerator.SourceFile> inputs = List.of(src("Person.java", """
			package test.views;
			import java.util.Set;
			import org.aksw.jenax.annotation.reprogen.Iri;
			import org.aksw.jenax.annotation.reprogen.ResourceView;
			import org.apache.jena.rdf.model.Resource;

			@ResourceView
			interface Person extends Resource {
				@Iri("ex:name") String getName();
				void setName(String name);
				@Iri("ex:email") String getEmail();
				@Iri("ex:nicknames") Set<String> getNicknames();
				void setNicknames(Set<String> nicknames);
			}

			@ResourceView
			interface Club extends Resource {
				@Iri("ex:president") President getPresident();
				void setPresident(President p);

				interface President extends Resource {
					@Iri("ex:title") String getTitle();
				}
			}
			"""));

		ResourceViewCodeGenerator.GenerationResult result = generator().generate(inputs);
		assertEquals(2, result.generated().size(), () -> "skipped: " + result.skipped());

		Path classesDir = tmp.resolve("classes");
		compileTogether(inputs, result.generated(), classesDir);

		try(URLClassLoader loader = new URLClassLoader(new URL[] { classesDir.toUri().toURL() }, getClass().getClassLoader())) {
			Class<?> implClass = loader.loadClass("test.views.Person$$ResourceViewImpl");
			runPersonBehavior(implClass);
		}
	}

	private void runPersonBehavior(Class<?> implClass) throws Exception {
		Model model = org.apache.jena.rdf.model.ModelFactory.createDefaultModel();
		Resource res = model.createResource(EX + "p/1");

		Object impl = implClass
			.getConstructor(org.apache.jena.graph.Node.class, org.apache.jena.enhanced.EnhGraph.class)
			.newInstance(res.asNode(), (org.apache.jena.rdf.model.impl.ModelCom)model);

		Method setName = implClass.getMethod("setName", String.class);
		Method getName = implClass.getMethod("getName");
		Method getEmail = implClass.getMethod("getEmail");
		Method setNicknames = implClass.getMethod("setNicknames", Set.class);
		Method getNicknames = implClass.getMethod("getNicknames");

		org.apache.jena.rdf.model.Property nameProp = model.createProperty(EX + "name");
		org.apache.jena.rdf.model.Property nickProp = model.createProperty(EX + "nicknames");

		// Unset scalar: null
		assertNull(getName.invoke(impl));

		// Scalar setter writes a literal; getter reads the first element back.
		setName.invoke(impl, "Ada");
		assertTrue(model.contains(res, nameProp, "Ada"), model.toString());
		assertEquals("Ada", getName.invoke(impl));

		// Setter replaces rather than appends.
		setName.invoke(impl, "Augusta");
		assertEquals(1, countStatements(model, res, nameProp), model.toString());
		assertEquals("Augusta", getName.invoke(impl));

		// Collection setter clears + adds all.
		@SuppressWarnings("unchecked")
		Set<String> initial = Set.of("add", "lovelace");
		setNicknames.invoke(impl, initial);
		assertEquals(2, countStatements(model, res, nickProp), model.toString());
		@SuppressWarnings("unchecked")
		Set<String> back = (Set<String>)getNicknames.invoke(impl);
		assertEquals(initial, back);

		setNicknames.invoke(impl, Set.of("only"));
		assertEquals(1, countStatements(model, res, nickProp), model.toString());
		@SuppressWarnings("unchecked")
		Set<String> back2 = (Set<String>)getNicknames.invoke(impl);
		assertEquals(Set.of("only"), back2);

		// Still unset after all that: null
		assertNull(getEmail.invoke(impl));
	}

	private static int countStatements(Model model, Resource res, org.apache.jena.rdf.model.Property prop) {
		int n = 0;
		var it = model.listStatements(res, prop, (org.apache.jena.rdf.model.RDFNode)null);
		while(it.hasNext()) {
			it.next();
			n++;
		}
		return n;
	}

	// ---------------------------------------------------------------- helpers

	private record GeneratedFile(String packageName, String simpleName, String code) {
	}

	/** Writes inputs + generated sources into one tree and compiles them all with the system javac. */
	private static void compileTogether(List<ResourceViewCodeGenerator.SourceFile> inputs,
			List<ResourceViewCodeGenerator.GeneratedView> generated, Path classesDir) throws Exception {
		Path sourceRoot = classesDir.resolve("src");

		for(ResourceViewCodeGenerator.SourceFile sf : inputs) {
			writeSource(sourceRoot, packageOf(sf.javaSource()), simpleNameOf(sf.fileNameHint()), sf.javaSource());
		}
		List<GeneratedFile> genFiles = new ArrayList<>();
		for(var gv : generated) {
			String fileName = gv.implJvmName().substring(gv.packageName().isEmpty() ? 0 : gv.packageName().length() + 1);
			writeSource(sourceRoot, gv.packageName(), fileName, gv.sourceCode());
			genFiles.add(new GeneratedFile(gv.packageName(), fileName, gv.sourceCode()));
		}
		Files.createDirectories(classesDir);

		List<String> fileNames;
		try(var walk = Files.walk(sourceRoot)) {
			fileNames = walk.filter(Files::isRegularFile).map(Path::toString).toList();
		}

		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertNotNull(compiler, "no system javac available - tests need a JDK, not just a JRE");

		var options = new ArrayList<>(List.of("-classpath", System.getProperty("java.class.path"),
			"-d", classesDir.toString(), "-proc:none"));

		try(ByteArrayOutputStream os = new ByteArrayOutputStream()) {
			javax.tools.StandardJavaFileManager fileManager = (javax.tools.StandardJavaFileManager)compiler
				.getStandardFileManager(null, null, StandardCharsets.UTF_8);
			Iterable<? extends JavaFileObject> compilationUnits = fileManager.getJavaFileObjectsFromStrings(fileNames);
			var task = compiler.getTask(new PrintWriter(os), fileManager,
				(diagnostics) -> { }, options, null, compilationUnits);
			boolean ok = task.call();
			if(!ok) {
				throw new AssertionError("Generated code failed to compile:\n" + os.toString(StandardCharsets.UTF_8)
					+ "\n--- generated sources ---\n" + genFiles.stream()
						.map(f -> "==== " + f.packageName() + "/" + f.simpleName() + " ====\n" + f.code())
						.reduce("", (a, b) -> a + "\n" + b));
			}
		}
	}

	private static void writeSource(Path sourceRoot, String packageName, String simpleName, String code) throws Exception {
		String pkgPath = packageName == null || packageName.isEmpty() ? "" : packageName.replace('.', '/');
		Path dir = pkgPath.isEmpty() ? sourceRoot : sourceRoot.resolve(pkgPath);
		Files.createDirectories(dir);
		Files.writeString(dir.resolve(simpleName + ".java"), code, StandardCharsets.UTF_8);
	}

	private static String packageOf(String javaSource) {
		for(String line : javaSource.split("\n")) {
			String t = line.trim();
			if(t.startsWith("package ")) {
				return t.substring("package ".length(), t.length() - 1).replace(";", "").trim();
			}
		}
		return "";
	}

	private static String simpleNameOf(String fileNameHint) {
		int dot = fileNameHint.lastIndexOf('.');
		String base = dot < 0 ? fileNameHint : fileNameHint.substring(0, dot);
		int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
		return slash < 0 ? base : base.substring(slash + 1);
	}
}