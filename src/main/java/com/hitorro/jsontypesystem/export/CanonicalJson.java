package com.hitorro.jsontypesystem.export;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic JSON text for exports (HITORRO-73). Maps are written in their iteration order (the
 * exporters use {@code LinkedHashMap} with a fixed property order) or, with {@code sortKeys}, in key
 * order. Lines end in {@code \n}, indentation is two spaces, non-ASCII is written as UTF-8, and there
 * are no timestamps or platform-dependent values.
 */
public final class CanonicalJson {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private CanonicalJson() {
    }

    /** Pretty-printed, insertion-ordered, with a trailing newline. */
    public static String pretty(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, true, false, 0);
        return sb.append('\n').toString();
    }

    /** Compact with keys sorted: the form that is hashed. */
    public static String compactSorted(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, false, true, 0);
        return sb.toString();
    }

    /** Parses JSON into maps (insertion ordered), lists, strings, numbers, booleans and nulls. */
    public static Object parse(String json) {
        return MAPPER.readValue(json, Object.class);
    }

    public static String sha256(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("sha256:");
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(StringBuilder sb, Object v, boolean pretty, boolean sort, int depth) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            quote(sb, s);
        } else if (v instanceof Boolean || v instanceof Integer || v instanceof Long
                || v instanceof Short || v instanceof Byte) {
            sb.append(v);
        } else if (v instanceof Number n) {
            sb.append(new java.math.BigDecimal(n.toString()).stripTrailingZeros().toPlainString());
        } else if (v instanceof Map<?, ?> m) {
            Map<?, ?> src = sort ? new TreeMap<>(m) : m;
            if (src.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : src.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                newline(sb, pretty, depth + 1);
                quote(sb, String.valueOf(e.getKey()));
                sb.append(pretty ? ": " : ":");
                write(sb, e.getValue(), pretty, sort, depth + 1);
            }
            newline(sb, pretty, depth);
            sb.append('}');
        } else if (v instanceof Collection<?> c) {
            if (c.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append('[');
            boolean first = true;
            for (Object o : c) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                newline(sb, pretty, depth + 1);
                write(sb, o, pretty, sort, depth + 1);
            }
            newline(sb, pretty, depth);
            sb.append(']');
        } else {
            throw new IllegalArgumentException("unsupported JSON value " + v.getClass());
        }
    }

    private static void newline(StringBuilder sb, boolean pretty, int depth) {
        if (pretty) {
            sb.append('\n').append("  ".repeat(depth));
        }
    }

    private static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    static List<Object> asList(Object o) {
        return o == null ? new ArrayList<>() : (List<Object>) o;
    }
}
