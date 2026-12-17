package org.aksw.jena.resourceviews.util.datatype;

public interface CollectionType
    extends DataType
{
    DataType getCollectionType();
    DataType getItemType();
}
