package org.aksw.jena.resourceviews.util.datatype;

public interface MapType
    extends DataType
{
    DataType getKeyType();
    DataType getValueType();
}
