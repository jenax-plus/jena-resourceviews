# Jena Resource Views

Annotation-driven Java proxy generator for [Apache Jena](https://jena.apache.org/). It creates
implementations for the Jena `Resource` interface based on annotations, making it easy to define
Java domain models whose getters and setters read from and write to an RDF model.

Jena `Resource`s are stateless views over an RDF graph — this project makes creating custom
views effortless: instead of mapping RDF *into* Java classes (POJOs), you declare Java *views*
over RDF resources and retain full access to the underlying model in both directions.

## Modules

| Module | Description | Java packages |
|---|---|---|
| `jena-resourceviews-annotations` | The mapping annotations (`@Iri`, `@IriNs`, `@Namespace`, `@RdfType`, `@ResourceView`, ...) — pure, dependency-free | `org.aksw.jenax.annotation.reprogen` |
| `jena-resourceviews-shared` | Shared utilities: annotation handling plus the Jena ARQ helpers (`Vars`, `NodeTransformLib2`, `PrefixMappingTrie`, `DefaultPrefixes`, ...) | `org.aksw.jenax.reprogen.shared`, `org.aksw.jena.resourceviews.util` |
| `jena-resourceviews-collections` | RDF-backed collection & map views (List/Set/Map over a model) + the type decider. Extracted from jenax's `arq-collections`. | `org.aksw.jena.resourceviews.collections.*` |
| `jena-resourceviews-core` | The dynamic proxy generator and Jena registration machinery (`JenaPluginUtils`) | `org.aksw.jenax.reprogen.*` |
| `jena-resourceviews-shacl` | SHACL shape generation from annotated views (incl. the schema view interfaces, extracted from jenax's `datashapes`) | `org.aksw.jenax.reprogen.shacl`, `org.aksw.jena.resourceviews.shacl.schema` |
| `jena-resourceviews-codegen` | Build-time code generator: analyzes `@ResourceView` sources and emits plain-Java `ResourceImpl` subclasses (no runtime bytecode generation). Also usable as a plain library. | `org.aksw.jena.resourceviews.codegen.*` |
| `jena-resourceviews-maven-plugin` | Maven plugin (`resourceviews:generate`) wrapping the code generator: generated sources + `META-INF/resourceviews.index` for core's registration hook | `org.aksw.jena.resourceviews.maven` |
| `jena-resourceviews-jpa` | **Disabled & deprecated.** The legacy Java-RDF mapper — code kept in the repo but out of the reactor (see Provenance). | `org.aksw.jena_sparql_api.mapper.*` (legacy) |
| `jena-resourceviews-benchmarks` | JMH benchmark suite (aggregator for `jena-resourceviews-benchmarks-jmh`). Skipped in normal builds; opt in with `-Dbenchmark.skip=false`. See its README. | `org.aksw.jena.resourceviews.benchmark` (test-only) |
| `jena-resourceviews-bom` | Bill of Materials for consumers: import to align versions of all published library artifacts. Published flattened — self-contained, no parent reference. | — |

> **Note on package names:** the extracted code keeps its original `org.aksw.jenax.*` /
> `org.aksw.jena_sparql_api.*` packages where published jenax artifacts interact with it at runtime —
> e.g. `jenax-arq-collections`' `TypeDeciderImpl` looks up the annotation classes **by class identity**,
> so renaming them would silently break type registration against the published jars. Code *extracted*
> from jenax and renamed into this project (collections, ARQ helpers, SHACL schema interfaces) uses the
> new `org.aksw.jena.resourceviews.*` namespace — nothing external resolves those by name, and renamed
> FQCNs avoid shipping duplicate classes next to published jenax jars.

## Jenax independence

The active modules build against **Apache Jena + aksw-commons only** — no `org.aksw.jenax` dependency
anywhere in the reactor (poms included), verified via `dependency:tree`. The jenax.version pins, the
jenax-bom import and all legacy-artifact exclusions have been removed. The exception is the disabled
`jena-resourceviews-jpa`, whose pom still references jenax (it is not built).

## Maven

Direct dependency:

```xml
<dependency>
  <groupId>org.aksw.jena.resourceviews</groupId>
  <artifactId>jena-resourceviews-core</artifactId>
  <version>0.9.0-SNAPSHOT</version>
</dependency>
```

Or import the BOM and drop all version tags (recommended when consuming several modules):

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.aksw.jena.resourceviews</groupId>
      <artifactId>jena-resourceviews-bom</artifactId>
      <version>0.9.0-SNAPSHOT</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>org.aksw.jena.resourceviews</groupId>
    <artifactId>jena-resourceviews-core</artifactId>
  </dependency>
</dependencies>
```

The BOM manages only this project's artifacts — for Jena version alignment, import Apache's
`jena-bom` alongside it. The published BOM is flattened (`flatten-maven-plugin`, mode `bom`,
following the jena-forks pattern): self-contained, no parent reference to resolve.

## Quick Start

```java
import org.aksw.jenax.annotation.reprogen.Iri;
import org.aksw.jenax.annotation.reprogen.IriNs;
import org.aksw.jenax.annotation.reprogen.Namespace;
import org.aksw.jenax.reprogen.core.JenaPluginUtils;

@Namespace(prefix = "foaf", value = "http://xmlns.com/foaf/0.1/")
public interface Person // Interface must be public
    extends Resource // Required for Jena
{
    @IriNs("foaf")
    String getFirstName();
    Person setFirstName(String firstName);
}
```

Register the view and use it:

```java
JenaPluginUtils.registerResourceClasses(Person.class);

Person person = ModelFactory.createDefaultModel().createResource().as(Person.class);
person.setFirstName("John");
RDFDataMgr.write(System.out, person.getModel(), RDFFormat.TURTLE_PRETTY);
```

See `jena-resourceviews-core/README.md` for the full usage guide (collections, polymorphic
collection views, step-by-step setup, Jena lifecycle plugins).

## Build-time Code Generation

Instead of creating view implementations through runtime bytecode generation (ByteBuddy proxies),
the `jena-resourceviews-maven-plugin` can generate **plain Java implementation classes** at build
time. The generated `<View>$$ResourceViewImpl` classes extend Jena's `ResourceImpl` and compose the
RDF-backed collection primitives from `jena-resourceviews-collections` directly — no invocation
handlers, no proxying at runtime:

```xml
<plugin>
  <groupId>org.aksw.jena.resourceviews</groupId>
  <artifactId>jena-resourceviews-maven-plugin</artifactId>
  <version>0.7.0-SNAPSHOT</version>
  <executions>
    <execution>
      <goals>
        <goal>generate</goal> <!-- binds to generate-sources -->
      </goals>
      <configuration>
        <!-- optional: restrict scanning to these packages (default: all compile source roots) -->
        <sourcePackages>
          <sourcePackage>com.example.model</sourcePackage>
        </sourcePackages>
      </configuration>
    </execution>
  </executions>
</plugin>
```

Generated sources land in `target/generated-sources/resourceviews` (added as a compile source root),
and a `META-INF/resourceviews.index` describes them to the runtime. Registration is automatic:
`JenaPluginUtils.scan(...)` picks up all index entries on the classpath, or call
`JenaPluginUtils.registerGeneratedResourceViews()` explicitly when you register classes manually —
after that, `model.createResource(...).as(View.class)` yields the generated implementation.

Code generation mirrors the proxy path's semantics accessor for accessor (same view composition, same
converter selection, same clear+add write behavior) and is deliberately conservative: any view shape it
cannot mirror faithfully — map or list accessors, dynamic collection getters, `@Inverse`,
`@HashId`/`@StringId`, class-based views — is **skipped with a warning** and keeps working through the
existing runtime proxy path. Both paths can coexist in one project.

## Provenance

Extracted from [jenax](https://github.com/Scaseco/jenax) ("Reprogen" = *Resource Proxy Generator*)
into an independent project, in two waves:

1. **Coordinate-only extraction** of `jenax-reprogen-parent` (shared/core/shacl/jpa) and
   `jenax-annotations-reprogen`: new `groupId`/`artifactId`s, sources byte-identical.
2. **Jenax independence**: the remaining jenax couplings were removed —
   * `jena-resourceviews-collections` ← jenax's `jenax-arq-collections` (49 classes + tests),
     renamed to `org.aksw.jena.resourceviews.collections.*`; this also closes the annotation-identity
     coupling: the extracted `TypeDeciderImpl` resolves `@RdfType` from *this project's* annotations.
   * The Jena-only ARQ helpers core needed (`Vars`, `NodeTransformLib2`, `SimpleImplementation`,
     `ImplementationLazy`, `PrefixMappingTrie`, `SetFromGraph`, `DefaultPrefixes` + prefix resources)
     moved into `jena-resourceviews-shared` under `org.aksw.jena.resourceviews.util`.
   * The SHACL schema view interfaces (← jenax's `jenax-arq-datashapes`) were copied into the shacl
     module, trimmed of their one unused heavy edge (`getGenericPatterns()`/`TripleFilter`) with two
     trivial `TripleUtils` calls inlined; TopBraid SHACL is now a direct dependency.

Details worth knowing:

* `jena-resourceviews-jpa` is **disabled** (commented out of the reactor) but kept on disk: it is
  deprecated and its 85 import sites span six published jenax artifacts (fragment algebra, relations
  parser, SPARQL query parser, data-access framework). Reactivating it means re-adding its module
  entry *and* restoring a version source for those artifacts.
* The build pins `jena.version=6.4.0-SNAPSHOT`, matching what the extracted code was built against;
  bump once released versions exist. The root pom imports Apache's `jena-bom` — the true BOM, which
  manages every core artifact (including `jena-arq`) directly, so no per-artifact overrides are needed.

## Phase 2 (jenax side, planned, not yet done)

Remove `jenax-reprogen-parent` and `jenax-annotations-parent` from the jenax reactor and repoint its
consumers at this project. Old artifacts remain published on Maven Central for existing external
consumers. Verified by audit — the migration is **pom-only**:

* This project preserves the FQCNs that jenax code compiles against: all annotations stay
  `org.aksw.jenax.annotation.reprogen.*` (used by ~34 jenax modules), and the reprogen classes stay
  `org.aksw.jenax.reprogen.*` (all 40 `JenaPluginUtils` import sites in jenax keep working by name).
* Direct consumer poms to swap (~20): arq-collections, connection-extra/qlever, fromasfilter,
  plugins-bundle, sameas, models-* (14), facete-api/impl/data-query, fsrdfstore-facade,
  functionbinder-core, rx-dataaccess, shellgebra — plus consumers that got the classes
  transitively and only need their provider's pom updated.

Two scoping decisions from the audit:

1. **`jenax-arq-collections` must stay for now.** ~30 files outside it (facete-impl ×14, datashapes,
   conjure-core, cache, entityquery, connection-qlever, plugins-bundle, models-dcat-api,
   rx-dataaccess) import its old `org.aksw.jena_sparql_api.*` FQCNs. Phase 2a keeps the module and
   only swaps *its* annotations dependency to this project; an optional Phase 2b remaps those ~30
   files to the renamed `org.aksw.jena.resourceviews.collections.*` classes and deletes
   arq-collections, removing the duplicate code. Old/new stacks coexist safely in between: nothing
   passes a `TypeDecider` explicitly across the boundary (audit: zero call sites), so the two
   registries never meet — annotations remain a single class-identity source either way.
2. **`jenax-reprogen-jpa`:** decide its fate explicitly — leave it in jenax (simplest; it still needs
   old-FQCN arq-collections) or reactivate `jena-resourceviews-jpa` here first.

Compatibility shims are *not* needed for this migration: the drop-in property comes from preserving
FQCNs, not from adapter classes. A `jenax`-namespace compat artifact (old FQCNs delegating to this
project) only becomes relevant if an external consumer surfaces that references the renamed
collections classes — decide at that point, once old artifacts are off consumer classpaths.

## Release process

Releases follow gitflow branching (`com.amashchenko.maven.plugin:gitflow-maven-plugin`, production
branch `main`, tags prefixed with `v`) and publish to Maven Central through the Sonatype Central
Portal (the `release` profile: GPG signing + central-publishing). SNAPSHOT builds need no profile —
they deploy to the AKSW Archiva snapshot repository. The flow below was verified end-to-end on a
scratch clone before being documented here.

**Prerequisites**

- Clean working tree, up to date on `develop` (the gitflow goals refuse dirty trees and cut the
  release branch *from develop*, not from wherever you happen to be)
- No `-SNAPSHOT` dependencies in the reactor (`allowSnapshots=false` is the default; override with
  `-DallowSnapshots=true` if ever needed)
- `~/.m2/settings.xml`: a `<server>` with id `central` (Central Portal credentials); the GPG key
  named by `gpg.keyname` (default `AKSW`) must be usable from gpg-agent

**Steps** (run from the repository root)

1. *Start the release:*
   ```console
   mvn gitflow:release-start
   ```
   Creates `release/X.Y.Z` from `develop`, strips `-SNAPSHOT` from all versions, commits. It prompts
   for the release version; add `-B -DreleaseVersion=X.Y.Z` to run it non-interactively (batch mode
   also suppresses the plugin's other prompts).
2. *Publish while on the release branch* — its version has no `-SNAPSHOT`, which is what routes the
   upload to Central instead of Archiva:
   ```console
   mvn clean deploy -Prelease
   ```
   GPG-signs every artifact and uploads sources, javadoc and jars via the Central Portal plugin.
3. *Finish:*
   ```console
   mvn gitflow:release-finish
   ```
   Runs a final internal clean build as a safety gate, then merges into `main` (`--no-ff`), creates
   tag `vX.Y.Z`, back-merges the tag into `develop`, bumps `develop` to the next development version
   (**patch** by default — pass `-DdevelopmentVersion=X.Y.(Z+1)-SNAPSHOT` for a different bump) and
   deletes the release branch.
4. *Push:* the plugin does **not** push by default (`pushRemote=false`). Push `main`, `develop` and
   the tag yourself:
   ```console
   git push origin main develop --tags
   ```
   If GitHub branch protection blocks direct pushes to `main`/`develop`, a maintainer with bypass
   rights must do this step (or the rules adjusted for release merges).

**Notes**

- Before starting any release, run `make release-dryrun` (`mvn clean verify -Prelease`): full tests +
  sources/javadoc jar attachment + GPG signing, uploading nothing. It is the exact pipeline Central
  will require, minus the upload.
- Snapshot deploys are profile-free: `make deploy-snapshots` publishes `X.Y.Z-SNAPSHOT` to
  `https://maven.aksw.org/archiva/repository/snapshots`.
- The first Central upload of these coordinates requires the namespace (`org.aksw.jena.resourceviews`)
  to be registered and validated in the Sonatype Central Portal; later releases go through normally.
- Ordering dependency for downstream repos: a `jenax` release that consumes published resourceviews
  artifacts needs a non-SNAPSHOT version here first, because Central rejects SNAPSHOT dependencies.

## License

Apache License 2.0