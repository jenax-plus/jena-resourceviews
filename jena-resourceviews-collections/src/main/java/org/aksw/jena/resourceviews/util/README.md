# Vendored helpers: org.aksw.jena.resourceviews.util.*

These classes were copied from the **aksw-commons 0.9.13** sources jars
(`~/.m2/repository/org/aksw/commons/aksw-commons-{collections,beans,lambdas-serializable,utils}`)
to remove that project's dependencies from the jena-resourceviews build, then repackaged under
this project's namespace so nothing outside `org.aksw.jena.resourceviews.*` needs to know about
their upstream origin.

Original package → new package mapping:

| aksw-commons 0.9.13                          | this repository                                          |
|----------------------------------------------|----------------------------------------------------------|
| `org.aksw.commons.beans.datatype.*`          | `org.aksw.jena.resourceviews.util.datatype.*`            |
| `org.aksw.commons.beans.model.MethodHandleLookup` | `org.aksw.jena.resourceviews.util.reflect.MethodHandleLookup` |
| `org.aksw.commons.lambda.serializable.*`     | `org.aksw.jena.resourceviews.util.function.*`            |
| `org.aksw.commons.collections.**`            | `org.aksw.jena.resourceviews.util.collections.**`        |
| `org.aksw.commons.util.{convert,obj,reflect,string,traverse}.*` | `org.aksw.jena.resourceviews.util.{convert,obj,reflect,string,traverse}.*` |

Most classes were trimmed to the members this repository actually uses (e.g. `StringUtils` is
reduced to `md5Hash`, `ClassUtils` to its hierarchy-walking helpers). Two mechanical deviations
from upstream are noted in-file: `MethodHandleLookup` inlines the ReflectionUtils/MemoizedSupplier
machinery, and the type-decoder family keeps upstream's (unused) `java.awt.List` import for
behavioral parity. Upstream: https://github.com/aksw/aksw-commons — when re-syncing, diff against
the 0.9.13 sources jars and expect intentional deltas from trimming and repackaging.
