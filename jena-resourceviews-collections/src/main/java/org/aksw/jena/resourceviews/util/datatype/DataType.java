package org.aksw.jena.resourceviews.util.datatype;

// Trimmed from aksw-commons 0.9.13: the unreferenced is/asListType/isMapType/asMapType defaults
// are dropped, as are all four java.* imports (upstream carried them without using them either).

/**
 * An API over Java types to ease access to item types of collection types and
 * key/value types of maps.
 *
 * @author raven
 *
 */
public interface DataType {
    default boolean isScalarType() {
        return this instanceof ScalarType;
    }

    default ScalarType asScalarType() {
        return (ScalarType)this;
    }


    default boolean isSetType() {
        return this instanceof SetType;
    }

    default SetType asSetType() {
        return (SetType)this;
    }
}
