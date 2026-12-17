package org.aksw.jena.resourceviews.util.reflect;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.aksw.jena.resourceviews.util.traverse.BreadthFirstSearchLib;

// Trimmed from aksw-commons 0.9.13: only the hierarchy-walking helpers used by
// jena-resourceviews retained (bfsStream in NodeMapperFromTypeMapper, getMostSpecificSubclasses
// in ResourceUtils, plus their internals). The slf4j logging of upstream belonged to removed code.
/**
 * @author Claus Stadler
 *
 * Date: 6/3/11
 */
public class ClassUtils {

    public static Stream<Class<?>> getDirectSuperclassAndInterfaces(Class<?> cls) {
        return Stream.concat(
                Optional.ofNullable(cls.getSuperclass()).stream(),
                Stream.of(cls.getInterfaces()));
    }

    /** Stream a classes super class and interfaces as lists of breadths */
    public static Stream<List<Class<?>>> bfsStream(Class<?> start) {
        return BreadthFirstSearchLib.stream(
                Collections.singletonList(start),
                ClassUtils::getDirectSuperclassAndInterfaces,
                () -> Collectors.toList());
    }

    public static Set<Class<?>> getMostSpecificSubclasses(Class<?> given, Collection<Class<?>> classes) {
        // Filter the set by all classes that are a subclass of the given one
        Set<Class<?>> tmp = classes.stream()
            .filter(given::isAssignableFrom)
            .collect(Collectors.toSet());

        Set<Class<?>> result = getNonSubsumedClasses(tmp);
        return result;
    }


    public static Set<Class<?>> getNonSubsumedClasses(Collection<Class<?>> classes) {
        // Retain all classes which are not a super class of any other
        Set<Class<?>> result = classes.stream()
            .filter(c -> classes.stream()
                    .filter(d -> !c.equals(d)) // Do not compare classes to itself
                    .noneMatch(c::isAssignableFrom))
            .collect(Collectors.toSet());

        return result;
    }
}
