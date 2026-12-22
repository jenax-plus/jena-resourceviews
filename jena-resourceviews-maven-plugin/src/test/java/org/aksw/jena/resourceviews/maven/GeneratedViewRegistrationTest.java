package org.aksw.jena.resourceviews.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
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

import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import org.aksw.jenax.reprogen.core.JenaPluginUtils;
import org.aksw.jena.resourceviews.codegen.ResourceViewCodeGenerator;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The full story end to end: view interfaces are analyzed by jena-resourceviews-codegen, the generated sources are
 * compiled with a real javac, the META-INF/resourceviews.index is placed on a (child) classpath, and
 * {@link JenaPluginUtils#registerGeneratedResourceViews()} picks them up - after which plain
 * {@code model.createResource(...).as(View.class)} yields the generated implementation (no ByteBuddy proxy) whose
 * accessors read and write the model exactly like the runtime path.
 */
class GeneratedViewRegistrationTest {

	private static final String EX = "http://example.org/";

	@BeforeAll
	static void initJena() {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String VIEW_SOURCE = """
		package test.views;
		import java.util.Set;
		import org.aksw.jenax.annotation.reprogen.Iri;
		import org.aksw.jenax.annotation.reprogen.ResourceView;
		import org.apache.jena.rdf.model.Resource;

		@ResourceView
		public interface Person extends Resource {
			@Iri("ex:name") String getName();
			void setName(String name);
			@Iri("ex:email") String getEmail();
			@Iri("ex:nicknames") Set<String> getNicknames();
			void setNicknames(Set<String> nicknames);
		}
		""";

	@Test
	void generatedImplementationIsRegisteredViaIndexAndBehaves(@TempDir Path work) throws Exception {
		// 1. Generate
		ResourceViewCodeGenerator.GenerationResult result = new ResourceViewCodeGenerator(Map.of("ex", EX))
			.generate(List.of(new ResourceViewCodeGenerator.SourceFile("Person.java", VIEW_SOURCE)));
		assertEquals(1, result.generated().size(), () -> "skipped: " + result.skipped());

		// 2. Lay out sources (view interface + generated impl) and compile them together
		Path classesDir = work.resolve("classes");
		Path sourceRoot = classesDir.resolve("src").resolve("test").resolve("views");
		Files.createDirectories(sourceRoot);
		Files.writeString(sourceRoot.resolve("Person.java"), VIEW_SOURCE, StandardCharsets.UTF_8);

		ResourceViewCodeGenerator.GeneratedView gv = result.generated().get(0);
		String implFileName = gv.implJvmName().substring(gv.packageName().length() + 1) + ".java";
		Files.writeString(sourceRoot.resolve(implFileName), gv.sourceCode(), StandardCharsets.UTF_8);

		compileAll(classesDir);

		// The index resource goes onto the classpath exactly where the core hook looks for it
		Path metaInf = classesDir.resolve("META-INF");
		Files.createDirectories(metaInf);
		Files.writeString(metaInf.resolve("resourceviews.index"),
			String.join("\n", result.indexLines()) + "\n", StandardCharsets.UTF_8);

		// 3. Register through the hook with the generated classes as the thread context classloader
		URLClassLoader child = new URLClassLoader(new URL[] { classesDir.toUri().toURL() }, getClass().getClassLoader());
		ClassLoader saved = Thread.currentThread().getContextClassLoader();
		try {
			Thread.currentThread().setContextClassLoader(child);
			JenaPluginUtils.registerGeneratedResourceViews();

			Model model = ModelFactory.createDefaultModel();
			Resource res = model.createResource(EX + "p/1");
			Class<?> personClass = child.loadClass("test.views.Person");

			// Resource.as(Class<T>) is not statically usable with a runtime-loaded interface - reflect into it.
			Method asMethod = Resource.class.getMethod("as", Class.class);
			Object person = asMethod.invoke(res, personClass);
			assertNotNull(person);
			// The generated class - not a ByteBuddy proxy, not a plain ResourceImpl
			assertEquals("Person$$ResourceViewImpl", person.getClass().getSimpleName());
			assertTrue(person instanceof org.apache.jena.rdf.model.impl.ResourceImpl);

			Method setName = personClass.getMethod("setName", String.class);
			Method getName = personClass.getMethod("getName");
			Method getEmail = personClass.getMethod("getEmail");
			Method setNicknames = personClass.getMethod("setNicknames", Set.class);
			Method getNicknames = personClass.getMethod("getNicknames");

			org.apache.jena.rdf.model.Property nameProp = model.createProperty(EX + "name");
			org.apache.jena.rdf.model.Property nickProp = model.createProperty(EX + "nicknames");

			assertNull(getName.invoke(person));

			setName.invoke(person, "Ada");
			assertTrue(model.contains(res, nameProp, "Ada"), model.toString());
			assertEquals("Ada", getName.invoke(person));

			// Setter replaces rather than appends - clear+add semantics like the proxy path.
			setName.invoke(person, "Augusta");
			assertEquals(1, countStatements(model, res, nameProp), model.toString());
			assertEquals("Augusta", getName.invoke(person));

			setNicknames.invoke(person, Set.of("add", "lovelace"));
			assertEquals(2, countStatements(model, res, nickProp), model.toString());
			@SuppressWarnings("unchecked")
			Set<String> back = (Set<String>)getNicknames.invoke(person);
			assertEquals(Set.of("add", "lovelace"), back);

			assertNull(getEmail.invoke(person));
		} finally {
			Thread.currentThread().setContextClassLoader(saved);
			child.close();
		}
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

	private static void compileAll(Path classesDir) throws Exception {
		Path sourceRoot = classesDir.resolve("src");
		List<String> fileNames;
		try(var walk = Files.walk(sourceRoot)) {
			fileNames = walk.filter(Files::isRegularFile)
				.filter(p -> p.toString().endsWith(".java"))
				.map(Path::toString).toList();
		}

		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertNotNull(compiler, "no system javac available - tests need a JDK");

		var options = new ArrayList<>(List.of("-classpath", System.getProperty("java.class.path"),
			"-d", classesDir.toString(), "-proc:none"));

		try(ByteArrayOutputStream os = new ByteArrayOutputStream()) {
			StandardJavaFileManager fileManager = (StandardJavaFileManager)compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8);
			Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromStrings(fileNames);
			boolean ok = compiler.getTask(new java.io.PrintWriter(os), fileManager, d -> { }, options, null, units).call();
			if(!ok) {
				throw new AssertionError("Compilation failed:\n" + os.toString(StandardCharsets.UTF_8));
			}
		}
	}
}