package org.aksw.jena.resourceviews.codegen.parse;

/**
 * Marks an annotation member value that was a class literal ({@code X.class}) in source. Kept distinct from string
 * literals so that e.g. {@code @ResourceView(A.class)} and hypothetical string-valued members cannot be confused.
 */
public record ClassRef(String typeNameAsWritten) {
}