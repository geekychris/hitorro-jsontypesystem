package com.hitorro.jsontypesystem.export;

/**
 * One classified difference between two descriptors. {@code path} is {@code type}, {@code type.field}
 * or {@code type.field.attribute}. Declared in increasing severity so {@link Kind#compareTo} orders by it.
 */
public record DescriptorChange(Kind kind, String path, String detail) implements Comparable<DescriptorChange> {

    public enum Kind {
        /** Changes indexing, enrichment or other projection behaviour but not the shape of stored documents. */
        PROJECTION_ONLY,
        /** Existing documents and readers stay valid. */
        ADDITIVE,
        /** Existing documents or readers can become invalid. */
        BREAKING
    }

    @Override
    public int compareTo(DescriptorChange o) {
        int c = path.compareTo(o.path);
        if (c != 0) {
            return c;
        }
        c = kind.compareTo(o.kind);
        return c != 0 ? c : detail.compareTo(o.detail);
    }

    @Override
    public String toString() {
        return kind + " " + path + ": " + detail;
    }
}
