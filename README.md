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
| `jena-resourceviews-jpa` | **Disabled & deprecated.** The legacy Java-RDF mapper — code kept in the repo but out of the reactor (see Provenance). | `org.aksw.jena_sparql_api.mapper.*` (legacy) |
| `jena-resourceviews-benchmarks` | JMH benchmark suite (aggregator for `jena-resourceviews-benchmarks-jmh`). Skipped in normal builds; opt in with `-Dbenchmark.skip=false`. See its README. | `org.aksw.jena.resourceviews.benchmark` (test-only) |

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

```xml
<dependency>
  <groupId>org.aksw.jena.resourceviews</groupId>
  <artifactId>jena-resourceviews-core</artifactId>
  <version>0.9.0-SNAPSHOT</version>
</dependency>
```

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
  bump once released versions exist. Note that the `apache-jena-libs` BOM only manages Jena's *extra*
  libs — core artifacts like `jena-arq` are version-managed explicitly in the root pom.

## Phase 2 (jenax side, planned, not yet done)

Remove `jenax-reprogen-parent` and `jenax-annotations-parent` from the jenax reactor and switch its
~18 consumer modules to the new coordinates. Old artifacts remain published on Maven Central for
existing external consumers. Note that jenax's own `arq-collections`/`datashapes` depend on the
annotation classes at compile time — they would need to consume this project's annotations artifact
or keep a forked copy.

## License

Apache License 2.0