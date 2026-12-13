package com.hitorro.jsontypesystem.export;

import java.nio.file.Path;
import java.util.Set;

/**
 * Knobs for an export run. {@code sourceRevision}: opaque label recorded in descriptors (default
 * {@code unspecified}). {@code projectionKinds}: kinds to record per-kind selection for; null means every
 * kind registered in {@code ProjectionKindRegistry} (so a classpath with "lucene" records it too).
 * {@code bundle}: one JSON Schema file for all types under {@code $defs}. {@code includeComputed}: Avro and
 * proto also emit computed fields. {@code protoNumbersFile}: JSON map type to field to number, read
 * and updated so protobuf field numbers survive removals and reordering.
 */
public record ExportOptions(String sourceRevision, Set<String> projectionKinds, boolean bundle,
                            boolean includeComputed, Path protoNumbersFile) {

    public static final String UNSPECIFIED = "unspecified";

    public static ExportOptions defaults() {
        return new ExportOptions(UNSPECIFIED, null, false, false, null);
    }

    public ExportOptions withRevision(String rev) {
        return new ExportOptions(rev, projectionKinds, bundle, includeComputed, protoNumbersFile);
    }

    public ExportOptions withKinds(Set<String> kinds) {
        return new ExportOptions(sourceRevision, kinds, bundle, includeComputed, protoNumbersFile);
    }

    public ExportOptions withBundle(boolean b) {
        return new ExportOptions(sourceRevision, projectionKinds, b, includeComputed, protoNumbersFile);
    }

    public ExportOptions withIncludeComputed(boolean b) {
        return new ExportOptions(sourceRevision, projectionKinds, bundle, b, protoNumbersFile);
    }

    public ExportOptions withProtoNumbers(Path p) {
        return new ExportOptions(sourceRevision, projectionKinds, bundle, includeComputed, p);
    }
}
