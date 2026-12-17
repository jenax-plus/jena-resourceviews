package org.aksw.jena.resourceviews.util.datatype;

import java.awt.List;
import java.util.Collection;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

// Trimmed from aksw-commons 0.9.13: newListType/newSetType dropped (unreferenced here);
// note the deliberate java.awt.List import below is upstream's and kept for behavioral parity.
public class DataTypes {

    public static CollectionType newCollectionType(Class<?> collectionType, Class<?> itemType) {
        CollectionType result;
        if (List.class.isAssignableFrom(collectionType)) {
            result = new ListTypeImpl(new ScalarTypeImpl(collectionType), of(itemType));
        } else if (Set.class.isAssignableFrom(collectionType) || Collection.class.isAssignableFrom(collectionType)) {
            result = new SetTypeImpl(new ScalarTypeImpl(collectionType), of(itemType));
        } else {
            throw new IllegalArgumentException("Unknown collection type; " + collectionType);
        }

        return result;
    }

    public static MapType newMapType(Class<?> keyType, Class<?> valueType) {
        return new MapTypeImpl(of(keyType), of(valueType));
    }

    public static DataType of(Class<?> clz) {
        DataType result;

        if (Set.class.isAssignableFrom(clz)) {
            Class<?> itemType = TypeUtils.extractItemType(clz);
            result = new SetTypeImpl(new ScalarTypeImpl(clz), of(itemType));
        } else if (List.class.isAssignableFrom(clz)) {
            Class<?> itemType = TypeUtils.extractItemType(clz);
            result = new ListTypeImpl(new ScalarTypeImpl(clz), of(itemType));
        } else if (Map.class.isAssignableFrom(clz)) {
            Entry<Class<?>, Class<?>> e = TypeUtils.extractMapTypes(clz);
            result = new MapTypeImpl(of(e.getKey()), of(e.getValue()));
        } else {
            result = new ScalarTypeImpl(clz);
        }

        return result;
    }
}
