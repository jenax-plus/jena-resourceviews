# Vendored: org.aksw.commons.*

These classes were copied from the **aksw-commons 0.9.13** sources jars
(`~/.m2/repository/org/aksw/commons/aksw-commons-{collections,beans,lambdas-serializable,utils}`)
to remove that project's dependencies from the jena-resourceviews build. The original package
names are kept verbatim so existing imports compile unchanged and public signatures keep their
FQCNs.

Most classes were trimmed to the members this repository actually uses (e.g. `StringUtils` is
reduced to `md5Hash`, `ClassUtils` to four reflection/BFS helpers). Upstream:
https://github.com/aksw/aksw-commons — when re-syncing, diff against the 0.9.13 sources jars and
expect intentional deltas from trimming.
