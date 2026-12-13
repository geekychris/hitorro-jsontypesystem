package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Avro schema (.avsc) text. Every field is a {@code ["null", T]} union with {@code "default": null};
 * arrays are nullable arrays of non-null items; referenced types are defined inline where first used and
 * by full name afterwards, so each file parses on its own. Computed fields are omitted unless
 * {@link ExportOptions#includeComputed()}.
 */
public final class AvroExporter implements TypeExporter {
    public static final String NAMESPACE = "com.hitorro.types";

    @Override public String format() { return "avro"; }

    @Override public String extension() { return ".avsc"; }

    @Override
    public String export(TypeDescriptor d, ExportContext ctx) {
        return CanonicalJson.pretty(named(d, ctx, new HashSet<>(), true));
    }

    private Object named(TypeDescriptor d, ExportContext ctx, Set<String> defined, boolean top) {
        if (d.isPrimitive()) {
            return primitive(d.primitive(), ctx);
        }
        String name = TypeExporter.identifier(d.name(), ctx);
        defined.add(d.name());
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("type", "record");
        rec.put("name", name);
        rec.put("namespace", NAMESPACE);
        if (d.description() != null && !d.description().isEmpty()) {
            rec.put("doc", d.description());
        }
        List<Object> fields = new ArrayList<>();
        for (FieldDescriptor f : d.fields()) {
            if (f.computed() && !ctx.options().includeComputed()) {
                continue;
            }
            Object t = f.primitive() != null ? primitive(f.primitive(), ctx) : reference(f, ctx, defined);
            if (f.vector()) {
                Map<String, Object> arr = new LinkedHashMap<>();
                arr.put("type", "array");
                arr.put("items", t);
                t = arr;
            }
            Map<String, Object> af = new LinkedHashMap<>();
            af.put("name", TypeExporter.identifier(f.name(), ctx));
            if (f.computed()) {
                af.put("doc", "derived from " + String.join(", ", f.derivedFrom()));
            }
            af.put("type", new ArrayList<>(java.util.Arrays.asList("null", t)));
            af.put("default", null);
            fields.add(af);
        }
        rec.put("fields", fields);
        return rec;
    }

    private Object reference(FieldDescriptor f, ExportContext ctx, Set<String> defined) {
        TypeDescriptor target = ctx.types().get(f.type());
        if (target == null) {
            ctx.report().warn("field '" + f.name() + "' references type '" + f.type() + "' that is not part of the export, exported as string");
            return "string";
        }
        if (defined.contains(target.name())) {
            return NAMESPACE + "." + TypeExporter.identifier(target.name(), ctx);
        }
        return named(target, ctx, defined, false);
    }

    static Object primitive(String prim, ExportContext ctx) {
        switch (prim) {
            case "string", "url":
                return "string";
            case "long":
                return "long";
            case "int", "short", "byte":
                return "int";
            case "double":
                return "double";
            case "float":
                return "float";
            case "boolean":
                return "boolean";
            case "date": {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", "long");
                m.put("logicalType", "timestamp-millis");
                return m;
            }
            default:
                ctx.report().warn("primitive '" + prim + "' has no Avro mapping, exported as string");
                return "string";
        }
    }
}
