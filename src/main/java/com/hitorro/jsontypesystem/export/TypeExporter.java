package com.hitorro.jsontypesystem.export;

/** Renders one {@link TypeDescriptor} as text. Implementations are pure and deterministic. */
public interface TypeExporter {
    /** CLI format name: {@code jsonschema}, {@code avro}, {@code proto}. */
    String format();

    /** File extension including the dot, e.g. {@code .schema.json}. */
    String extension();

    String export(TypeDescriptor descriptor, ExportContext ctx);

    /** Identifier-safe form of a name; warns when it had to change. */
    static String identifier(String raw, ExportContext ctx) {
        String s = raw.replaceAll("[^A-Za-z0-9_]", "_");
        if (s.isEmpty() || Character.isDigit(s.charAt(0))) {
            s = "_" + s;
        }
        if (!s.equals(raw)) {
            ctx.report().warn("name '" + raw + "' is not a valid identifier, exported as '" + s + "'");
        }
        return s;
    }
}
