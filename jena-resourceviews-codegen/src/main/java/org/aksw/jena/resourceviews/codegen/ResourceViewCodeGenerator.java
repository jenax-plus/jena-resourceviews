package org.aksw.jena.resourceviews.codegen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.aksw.jena.resourceviews.codegen.analyze.ViewAnalyzer;
import org.aksw.jena.resourceviews.codegen.parse.JavaSourcesParser;
import org.aksw.jena.resourceviews.codegen.parse.ParsedType;
import org.aksw.jena.resourceviews.codegen.parse.SourceUnit;

/**
 * Build-time entry point: parses the given Java sources, finds every {@code @ResourceView}-annotated interface and
 * produces a plain-Java implementation class for each view that code generation can mirror faithfully.
 *
 * <p>Views that cannot be mirrored (see {@link ViewAnalyzer}'s skip list) are reported as skipped with reasons -
 * they keep working through the runtime proxy path, so skipping is never a regression.</p>
 *
 * <p>The generator itself does no I/O: callers receive source texts and index lines and decide where files go.
 * The prefix seed should come from {@code DefaultPrefixes.get()} (as the runtime scan uses) plus whatever project
 * prefixes are configured, so that {@code @Iri}/{@code @IriNs} expansion matches the runtime byte for byte.</p>
 */
public class ResourceViewCodeGenerator {

	/** One input compilation unit. {@code fileNameHint} is only used for diagnostics. */
	public record SourceFile(String fileNameHint, String javaSource) {
	}

	/** A successfully generated implementation. */
	public record GeneratedView(
		String viewJvmName,
		String implJvmName,
		String packageName,
		/** JVM binary names to register the implementation under (view first, then @ResourceView value types). */
		List<String> registrationTypes,
		/** Complete compilation unit source, ready to be written as {@code <packageName>/<implJvmName>.java}. */
		String sourceCode) {
	}

	/** A view that was skipped, with the reasons - it keeps using the runtime proxy path. */
	public record SkippedView(String viewJvmName, List<String> reasons) {
	}

	public record GenerationResult(List<GeneratedView> generated, List<SkippedView> skipped) {

		/**
		 * Lines for the {@code META-INF/resourceviews.index} resource: one per generated view,
		 * {@code <viewJvmName> <implJvmName> <registrationType...>} - all space-separated JVM binary names.
		 */
		public List<String> indexLines() {
			List<String> result = new ArrayList<>();
			for(GeneratedView gv : generated) {
				StringBuilder sb = new StringBuilder(gv.viewJvmName()).append(' ').append(gv.implJvmName());
				for(String reg : gv.registrationTypes()) {
					sb.append(' ').append(reg);
				}
				result.add(sb.toString());
			}
			return List.copyOf(result);
		}
	}

	private final Map<String, String> prefixSeed;

	/**
	 * @param prefixSeed namespace prefix seed for {@code @Iri}/{@code @IriNs} expansion - typically the runtime's
	 *        {@code DefaultPrefixes.get()} content; must not be null (pass an empty map to start from scratch)
	 */
	public ResourceViewCodeGenerator(Map<String, String> prefixSeed) {
		this.prefixSeed = Map.copyOf(prefixSeed);
	}

	public GenerationResult generate(List<SourceFile> sources) {
		List<SourceUnit> units = new JavaSourcesParser().parseAll(toFileNameMap(sources));
		org.aksw.jena.resourceviews.codegen.analyze.ViewScan scan =
			new org.aksw.jena.resourceviews.codegen.analyze.ViewScan(units);

		ViewAnalyzer analyzer = new ViewAnalyzer(scan, prefixSeed);

		List<GeneratedView> generated = new ArrayList<>();
		List<SkippedView> skipped = new ArrayList<>();

		for(ParsedType t : scan.allTypes()) {
			if(t.annotationsOf("ResourceView").isEmpty()) {
				continue;
			}
			List<String> problems = new ArrayList<>();
			Optional<ViewAnalyzer.ViewPlan> plan = analyzer.analyze(t, problems);
			if(plan.isEmpty() || !problems.isEmpty()) {
				skipped.add(new SkippedView(t.toJvmName(), List.copyOf(problems)));
				continue;
			}
			try {
				String code = new org.aksw.jena.resourceviews.codegen.emit.ResourceViewImplEmitter()
					.emit(plan.get(), scan);
				String pkg = plan.get().packageName();
				String simple = plan.get().implSimpleName();
				String implJvmName = pkg == null || pkg.isEmpty() ? simple : pkg + "." + simple;
				generated.add(new GeneratedView(
					plan.get().viewJvmName(),
					implJvmName,
					pkg == null ? "" : pkg,
					plan.get().registrationTypes(),
					code));
			} catch(RuntimeException e) {
				// Emission problems (unresolvable type names etc.) are skip-worthy, never fatal: the view keeps
				// working through the proxy path.
				List<String> reasons = new ArrayList<>(problems);
				reasons.add("emission failed: " + e.getMessage());
				skipped.add(new SkippedView(t.toJvmName(), List.copyOf(reasons)));
			}
		}

		return new GenerationResult(List.copyOf(generated), List.copyOf(skipped));
	}

	private static Map<String, String> toFileNameMap(List<SourceFile> sources) {
		Map<String, String> result = new LinkedHashMap<>();
		for(SourceFile sf : sources) {
			result.put(sf.fileNameHint(), sf.javaSource());
		}
		return result;
	}
}