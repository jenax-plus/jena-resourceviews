package org.aksw.jena.resourceviews.maven;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.aksw.jena.resourceviews.codegen.ResourceViewCodeGenerator;
import org.aksw.jena.resourceviews.util.DefaultPrefixes;

/**
 * Generates plain Java implementations for all {@code @ResourceView}-annotated interfaces found in the project's
 * compile source roots, replacing runtime ByteBuddy proxying with ordinary compiled code.
 *
 * <p>Outputs:</p>
 * <ul>
 * <li>{@code <generatedSourcesDirectory>/<package path>/<View>$$ResourceViewImpl.java} - added to the compile
 *     source roots;</li>
 * <li>{@code META-INF/resourceviews.index} in the build output directory - read by jena-resourceviews-core's
 *     registration hook at runtime.</li>
 * </ul>
 *
 * <p>Views code generation cannot mirror faithfully (see the generator's skip rules) are reported as warnings and
 * keep working through the existing proxy path - generation never regresses a view.</p>
 */
@Mojo(name = "generate", defaultPhase = LifecyclePhase.GENERATE_SOURCES)
public class GenerateResourceViewsMojo extends AbstractMojo {

	/** Name of the index resource written into the build output directory. */
	static final String INDEX_FILE_NAME = "META-INF/resourceviews.index";

	@Parameter(defaultValue = "${project}", readonly = true, required = true)
	private MavenProject project;

	/** Directory receiving the generated implementation sources (added as a compile source root). */
	@Parameter(defaultValue = "${project.build.directory}/generated-sources/resourceviews")
	private File generatedSourcesDirectory;

	/**
	 * Optional package prefixes to scan - e.g. {@code ["com.example.model"]}. Default: all compile source roots.
	 * Matching is on the source file's path relative to its source root (package directory structure).
	 */
	@Parameter
	private List<String> sourcePackages;

	@Override
	public void execute() {
		List<Path> sourceRoots = new ArrayList<>();
		for(String root : project.getCompileSourceRoots()) {
			sourceRoots.add(new File(root).toPath());
		}

		List<ResourceViewCodeGenerator.SourceFile> sources = collectSources(sourceRoots);
		getLog().info("resourceviews:generate - scanning " + sources.size() + " source file(s) from "
			+ sourceRoots.size() + " source root(s)");

		Map<String, String> prefixSeed = defaultPrefixSeed();
		ResourceViewCodeGenerator generator = new ResourceViewCodeGenerator(prefixSeed);
		ResourceViewCodeGenerator.GenerationResult result = generator.generate(sources);

		for(ResourceViewCodeGenerator.SkippedView sv : result.skipped()) {
			getLog().warn("resourceviews:generate - skipping " + sv.viewJvmName()
				+ " (keeps using the runtime proxy path): " + String.join("; ", sv.reasons()));
		}

		writeSources(result.generated());
		project.addCompileSourceRoot(generatedSourcesDirectory.getAbsolutePath());
		writeIndex(result);

		getLog().info("resourceviews:generate - generated " + result.generated().size() + " implementation(s), skipped "
			+ result.skipped().size() + " view(s)");
	}

	private List<ResourceViewCodeGenerator.SourceFile> collectSources(List<Path> sourceRoots) {
		List<ResourceViewCodeGenerator.SourceFile> result = new ArrayList<>();
		for(Path root : sourceRoots) {
			if(!Files.isDirectory(root)) {
				continue;
			}
			try(Stream<Path> walk = Files.walk(root)) {
				List<Path> javaFiles = walk
					.filter(Files::isRegularFile)
					.filter(p -> p.toString().endsWith(".java"))
					.toList();
				for(Path p : javaFiles) {
					if(!matchesSourcePackages(root, p)) {
						continue;
					}
					String relative = root.relativize(p).toString();
					try {
						result.add(new ResourceViewCodeGenerator.SourceFile(relative,
							Files.readString(p, StandardCharsets.UTF_8)));
					} catch(IOException e) {
						throw new IOException("Failed to read source file " + p, e);
					}
				}
			} catch(IOException e) {
				throw new RuntimeException("Failed to scan source root " + root, e);
			}
		}
		return result;
	}

	/** Package-prefix filter on the path relative to the source root (package directory structure). */
	private boolean matchesSourcePackages(Path root, Path file) {
		if(sourcePackages == null || sourcePackages.isEmpty()) {
			return true;
		}
		String relative = root.relativize(file).toString().replace(File.separatorChar, '/');
		for(String pkg : sourcePackages) {
			String prefix = pkg.trim().replace('.', '/') + "/";
			if(relative.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	private static Map<String, String> defaultPrefixSeed() {
		return new LinkedHashMap<>(DefaultPrefixes.get().getNsPrefixMap());
	}

	private void writeSources(List<ResourceViewCodeGenerator.GeneratedView> generated) {
		if(generated.isEmpty()) {
			return;
		}
		for(ResourceViewCodeGenerator.GeneratedView gv : generated) {
			String packagePath = gv.packageName().isEmpty() ? "" : gv.packageName().replace('.', '/');
			Path dir = generatedSourcesDirectory.toPath();
			if(!packagePath.isEmpty()) {
				dir = dir.resolve(packagePath);
			}
			// The file name is the impl's simple name - strip the package prefix from the binary name.
			String fileName = gv.implJvmName().substring(gv.packageName().isEmpty() ? 0 : gv.packageName().length() + 1);
			Path target = dir.resolve(fileName + ".java");
			try {
				Files.createDirectories(target.getParent());
				Files.writeString(target, gv.sourceCode(), StandardCharsets.UTF_8);
				getLog().debug("resourceviews:generate - wrote " + target);
			} catch(IOException e) {
				throw new RuntimeException("Failed to write generated source " + target, e);
			}
		}
	}

	private void writeIndex(ResourceViewCodeGenerator.GenerationResult result) {
		File outputDirectory = new File(project.getBuild().getOutputDirectory());
		Path indexFile = outputDirectory.toPath().resolve(INDEX_FILE_NAME);
		try {
			Files.createDirectories(indexFile.getParent());
			// Deterministic overwrite: stale entries from removed views must not survive a rebuild.
			Files.writeString(indexFile, String.join("\n", result.indexLines())
				+ (result.indexLines().isEmpty() ? "" : "\n"), StandardCharsets.UTF_8);
			getLog().debug("resourceviews:generate - wrote " + indexFile);
		} catch(IOException e) {
			throw new RuntimeException("Failed to write " + INDEX_FILE_NAME + " under " + outputDirectory, e);
		}
	}
}