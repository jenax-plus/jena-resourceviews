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
| `jena-resourceviews-shared` | Shared utilities (annotation handling, prefixes) | `org.aksw.jenax.reprogen.shared` |
| `jena-resourceviews-core` | The dynamic proxy generator and Jena registration machinery (`JenaPluginUtils`) | `org.aksw.jenax.reprogen.*` |
| `jena-resourceviews-shacl` | SHACL shape generation from annotated views | `org.aksw.jenax.reprogen.shacl` |
| `jena-resourceviews-jpa` | **Deprecated.** The legacy Java-RDF mapper (SPARQL-backed JPA criteria queries) | `org.aksw.jena_sparql_api.mapper.*` (legacy) |
| `jena-resourceviews-benchmarks` | JMH benchmark suite (aggregator for `jena-resourceviews-benchmarks-jmh`). Skipped in normal builds; opt in with `-Dbenchmark.skip=false`. See its README. | `org.aksw.jena.resourceviews.benchmark` (test-only) |

> **Note on package names:** the extraction is a *coordinate-only* move — the Java packages keep
> their original `org.aksw.jenax.*` names on purpose. Published jenax artifacts (e.g.
> `jenax-arq-collections`' `TypeDeciderImpl`) look up these annotation classes **by class identity**
> at runtime, so renaming them would silently break type registration against the published jars.
> Any package rename must be a coordinated change across the whole ecosystem.

## Maven

```xml
<dependency>
  <groupId>org.aksw.jena.resourceviews</groupId>
  <artifactId>jena-resourceviews-core</artifactId>
  <version>0.9.0-SNAPSHOT</version>
</dependency>
```

## Quick Start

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

Extracted from [jenax](https://github.com/Scaseco/jenax) (`jenax-reprogen-parent` and
`jenax-annotations-reprogen`, "Reprogen" = *Resource Proxy Generator*) into an independent
project. The move is coordinate-only: new `groupId`/`artifactId`s, Java packages intentionally
unchanged (they are a runtime ABI shared with published jenax artifacts — see the note above).

Details worth knowing:

* The legacy reprogen artifacts (`jenax-reprogen-core/-shared`, `jenax-annotations-reprogen`) can
  still arrive transitively via published jenax dependencies. All module poms exclude them on every
  jenax edge so **this project is the single provider** of those classes — identical FQCNs, but two
  jars shipping them would invite divergence.
* `jena-resourceviews-jpa` declares an explicit dependency on `jena-resourceviews-core` because
  Jena subsystem plugins from jenax (e.g. `JenaPluginDatasetQuads`) load
  `org.aksw.jenax.reprogen.core.JenaPluginUtils` at startup; the legacy setup got that class
  transitively, which is now made explicit.
* The build pins `jena.version=6.4.0-SNAPSHOT` / `jenax.version=6.4.0-1-SNAPSHOT`, matching what
  the extracted code was built against in jenax; bump these once released versions exist.

## Phase 2 (planned, not yet done)

Remove `jenax-reprogen-parent` and `jenax-annotations-parent` from the jenax reactor and switch
its ~18 consumer modules to the new coordinates. Old artifacts remain published on Maven Central
for existing external consumers.

## License

Apache License 2.0