package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.List;

/** Warnings collected during an export (unmapped primitives, unresolved references). Never affects output bytes. */
public final class ExportReport {
    private final List<String> warnings = new ArrayList<>();

    public void warn(String message) {
        if (!warnings.contains(message)) {
            warnings.add(message);
        }
    }

    public List<String> warnings() {
        return warnings.stream().sorted().toList();
    }
}
