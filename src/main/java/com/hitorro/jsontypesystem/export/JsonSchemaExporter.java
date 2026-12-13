package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON Schema 2020-12. Stored and computed fields are properties; computed ones are {@code readOnly}
 * with {@code x-hitorro-derived}. See docs/type-export.md for the primitive mapping table.
 */
public final class JsonSchemaExporter implements TypeExporter {
    public static final String DIALECT = "https://json-schema.org/draft/2020-12/schema";
    public static final String BUNDLE_ID = "hitorro-types.schema.json";

    @Override public String format() { return "jsonschema"; }

    @Override public String extension() { return ".schema.json"; }

    @Override
    public String export(TypeDescriptor d, ExportContext ctx) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("$schema", DIALECT);
        root.put("$id", d.name() + extension());
        root.putAll(body(d, ctx, false));
        return CanonicalJson.pretty(root);
    }

    /** One file holding every given type under {@code $defs}. */
    public String exportBundle(Collection<TypeDescriptor> all, ExportContext ctx) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("$schema", DIALECT);
        root.put("$id", BUNDLE_ID);
        Map<String, Object> defs = new LinkedHashMap<>();
        for (TypeDescriptor d : all) {
            defs.put(d.name(), body(d, ctx, true));
        }
        root.put("$defs", defs);
        return CanonicalJson.pretty(root);
    }

    private Map<String, Object> body(TypeDescriptor d, ExportContext ctx, boolean bundle) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("title", d.name());
        if (d.description() != null && !d.description().isEmpty()) {
            s.put("description", d.description());
        }
        if (d.isPrimitive()) {
            s.putAll(primitive(d.primitive(), ctx));
        } else {
            s.put("type", "object");
            Map<String, Object> props = new LinkedHashMap<>();
            for (FieldDescriptor f : d.fields()) {
                props.put(f.name(), property(f, ctx, bundle));
            }
            s.put("properties", props);
        }
        s.put("x-hitorro-contentHash", d.contentHash());
        return s;
    }

    private Map<String, Object> property(FieldDescriptor f, ExportContext ctx, boolean bundle) {
        Map<String, Object> base = new LinkedHashMap<>();
        if (f.primitive() != null) {
            base.putAll(primitive(f.primitive(), ctx));
        } else {
            if (ctx.types().containsKey(f.type())) {
                base.put("$ref", bundle ? "#/$defs/" + f.type() : f.type() + extension());
            } else {
                // The config names a type that has no definition: accept anything rather than emit a dangling $ref.
                ctx.report().warn("field '" + f.name() + "' references type '" + f.type() + "' that is not defined, exported as an unconstrained schema");
                base.put("x-hitorro-unresolvedType", f.type());
            }
        }
        Map<String, Object> p = base;
        if (f.vector()) {
            p = new LinkedHashMap<>();
            p.put("type", "array");
            p.put("items", base);
        }
        if (f.i18n()) {
            p.put("x-hitorro-i18n", true);
        }
        if (f.computed()) {
            p.put("readOnly", true);
            Map<String, Object> der = new LinkedHashMap<>();
            der.put("inputs", new ArrayList<>(f.derivedFrom()));
            if (f.mapper() != null) {
                der.put("mapper", f.mapper());
            }
            p.put("x-hitorro-derived", der);
        }
        return p;
    }

    static Map<String, Object> primitive(String prim, ExportContext ctx) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (prim) {
            case "string" -> m.put("type", "string");
            case "url" -> {
                m.put("type", "string");
                m.put("format", "uri");
            }
            case "long" -> {
                m.put("type", "integer");
                m.put("format", "int64");
            }
            case "int", "short", "byte" -> {
                m.put("type", "integer");
                m.put("format", "int32");
            }
            case "double", "float" -> m.put("type", "number");
            case "boolean" -> m.put("type", "boolean");
            case "date" -> {
                m.put("type", "string");
                m.put("format", "date-time");
            }
            default -> {
                ctx.report().warn("primitive '" + prim + "' has no JSON Schema mapping, exported as string");
                m.put("type", "string");
            }
        }
        return m;
    }

}
