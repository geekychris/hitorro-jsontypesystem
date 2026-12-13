package com.hitorro.jsontypesystem.export;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * proto3 text. Referenced types are emitted as messages in the same file, so each file stands alone.
 * Non-repeated scalars are {@code optional} (presence = nullability); arrays are {@code repeated}.
 * Field numbers follow declaration order from 1 unless a numbers map is supplied, in which case existing
 * numbers are kept and a new field gets max+1; numbers of removed fields are never reused. Without a
 * numbers map the numbering is deterministic but NOT wire-stable across removals or reordering.
 */
public final class ProtoExporter implements TypeExporter {
    public static final String PACKAGE = "hitorro.types";
    private final Map<String, Map<String, Integer>> numbers;

    /** Numbering by declaration order only. */
    public ProtoExporter() {
        this(new TreeMap<>());
    }

    /** {@code numbers} (type to field to number) is read, and updated with every assignment made. */
    public ProtoExporter(Map<String, Map<String, Integer>> numbers) {
        this.numbers = numbers;
    }

    public Map<String, Map<String, Integer>> numbers() {
        return numbers;
    }

    @Override public String format() { return "proto"; }

    @Override public String extension() { return ".proto"; }

    @Override
    public String export(TypeDescriptor d, ExportContext ctx) {
        Set<String> order = new LinkedHashSet<>();
        collect(d, ctx, order);
        StringBuilder body = new StringBuilder();
        boolean[] usesTs = {false};
        for (String n : order) {
            TypeDescriptor t = n.equals(d.name()) ? d : ctx.types().get(n);
            body.append('\n').append(message(t, ctx, usesTs));
        }
        StringBuilder sb = new StringBuilder("syntax = \"proto3\";\n\npackage " + PACKAGE + ";\n");
        if (usesTs[0]) {
            sb.append("\nimport \"google/protobuf/timestamp.proto\";\n");
        }
        return sb.append(body).toString();
    }

    private void collect(TypeDescriptor d, ExportContext ctx, Set<String> out) {
        if (!out.add(d.name())) {
            return;
        }
        for (FieldDescriptor f : d.fields()) {
            if (included(f, ctx) && f.primitive() == null) {
                TypeDescriptor t = ctx.types().get(f.type());
                if (t != null && !t.isPrimitive()) {
                    collect(t, ctx, out);
                }
            }
        }
    }

    private static boolean included(FieldDescriptor f, ExportContext ctx) {
        return !f.computed() || ctx.options().includeComputed();
    }

    private String message(TypeDescriptor d, ExportContext ctx, boolean[] usesTs) {
        String msg = messageName(d.name(), ctx);
        StringBuilder sb = new StringBuilder();
        if (d.description() != null && !d.description().isEmpty()) {
            sb.append("// ").append(d.description().replace('\n', ' ')).append('\n');
        }
        sb.append("message ").append(msg).append(" {\n");
        if (d.isPrimitive()) {
            sb.append("  optional ").append(scalar(d.primitive(), ctx, usesTs)).append(" value = 1;\n");
        } else {
            Map<String, Integer> nums = numbers.computeIfAbsent(d.name(), k -> new TreeMap<>());
            for (FieldDescriptor f : d.fields()) {
                if (!included(f, ctx)) {
                    continue;
                }
                int number = nums.computeIfAbsent(f.name(), k -> next(nums));
                String type;
                boolean message = false;
                if (f.primitive() != null) {
                    type = scalar(f.primitive(), ctx, usesTs);
                    message = "date".equals(f.primitive());
                } else if (ctx.types().containsKey(f.type())) {
                    type = messageName(f.type(), ctx);
                    message = true;
                } else {
                    ctx.report().warn("field '" + f.name() + "' references type '" + f.type() + "' that is not part of the export, exported as string");
                    type = "string";
                }
                String label = f.vector() ? "repeated " : message ? "" : "optional ";
                sb.append("  ").append(label).append(type).append(' ')
                        .append(TypeExporter.identifier(f.name(), ctx)).append(" = ").append(number).append(";\n");
            }
        }
        return sb.append("}\n").toString();
    }

    private static int next(Map<String, Integer> nums) {
        int max = 0;
        for (int v : nums.values()) {
            max = Math.max(max, v);
        }
        int n = max + 1;
        return n >= 19000 && n <= 19999 ? 20000 : n; // 19000-19999 is reserved by protobuf
    }

    static String messageName(String typeName, ExportContext ctx) {
        StringBuilder sb = new StringBuilder();
        for (String part : TypeExporter.identifier(typeName, ctx).split("_")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.length() == 0 ? "T" : Character.isDigit(sb.charAt(0)) ? "T" + sb : sb.toString();
    }

    private static String scalar(String prim, ExportContext ctx, boolean[] usesTs) {
        switch (prim) {
            case "string", "url":
                return "string";
            case "long":
                return "int64";
            case "int", "short", "byte":
                return "int32";
            case "double":
                return "double";
            case "float":
                return "float";
            case "boolean":
                return "bool";
            case "date":
                usesTs[0] = true;
                return "google.protobuf.Timestamp";
            default:
                ctx.report().warn("primitive '" + prim + "' has no protobuf mapping, exported as string");
                return "string";
        }
    }
}
