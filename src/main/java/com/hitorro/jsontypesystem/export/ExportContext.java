package com.hitorro.jsontypesystem.export;

import java.util.Map;

/** What an exporter can see: every descriptor in the export (including referenced types), options, and the warning sink. */
public record ExportContext(Map<String, TypeDescriptor> types, ExportOptions options, ExportReport report) {
}
