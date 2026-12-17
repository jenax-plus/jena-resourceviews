package org.aksw.jena.resourceviews.util.collections;

// Trimmed from aksw-commons 0.9.13: only expectOneItem (used by JenaPluginUtils) retained.
public class IterableUtils {

    @Deprecated // Use guava Iterables.getOnlyElement(...)
    public static <T> T expectOneItem(Iterable<T> iterable) {
        return IteratorUtils.expectOneItem(iterable.iterator());
    }
}
