package org.aksw.jena.resourceviews.collections.util;

import com.google.common.collect.Range;

public interface CacheRangeInfo<I extends Comparable<I>> {
	boolean isCached(Range<I> range);
}
