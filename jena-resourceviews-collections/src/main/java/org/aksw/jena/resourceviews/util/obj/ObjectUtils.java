package org.aksw.jena.resourceviews.util.obj;

// Trimmed from aksw-commons 0.9.13: only getClass (used by NodeMapperFromTypeMapper) retained.
public class ObjectUtils {

    /** Return an object's class - returns null for a null argument */
    public static Class<?> getClass(Object object) {
        return object == null ? null : object.getClass();
    }
}
