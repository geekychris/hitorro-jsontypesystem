package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Just enough JSON Schema 2020-12 to check the exported schemas: type, properties, required, items,
 * allOf, enum, additionalProperties=false, and $ref (by $id, or #/$defs/... within a resource). Unknown
 * keywords are ignored; an unresolvable $ref is a violation, not a pass. Violations are
 * {@code "<json pointer>: <message>"}.
 */
final class MinimalSchemaValidator {
    private final Map<String, Object> resources;

    /** {@code resources}: $id to parsed schema. */
    MinimalSchemaValidator(Map<String, Object> resources) {
        this.resources = resources;
    }

    List<String> validate(String rootId, Object instance) {
        List<String> out = new ArrayList<>();
        Object root = resources.get(rootId);
        if (root == null) {
            out.add(": unknown schema " + rootId);
            return out;
        }
        check(root, rootId, instance, "", out);
        return out;
    }

    private void check(Object schemaObj, String resId, Object inst, String ptr, List<String> out) {
        if (schemaObj instanceof Boolean b) {
            if (!b) {
                out.add(ptr + ": schema is false");
            }
            return;
        }
        Map<String, Object> s = CanonicalJson.asMap(schemaObj);
        if (s.containsKey("$ref")) {
            String ref = (String) s.get("$ref");
            int hash = ref.indexOf('#');
            String targetRes = hash == 0 ? resId : hash < 0 ? ref : ref.substring(0, hash);
            Object target = resources.get(targetRes);
            if (hash >= 0 && ref.length() > hash + 2) {
                for (String part : ref.substring(hash + 2).split("/")) {
                    target = target instanceof Map<?, ?> m ? m.get(part) : null;
                }
            }
            if (target == null) {
                out.add(ptr + ": unresolved $ref " + ref);
            } else {
                check(target, targetRes, inst, ptr, out);
            }
        }
        if (s.containsKey("type") && !typeOk(s.get("type"), inst)) {
            out.add(ptr + ": expected " + s.get("type") + " but got " + kind(inst));
            return;
        }
        if (s.containsKey("enum") && !CanonicalJson.asList(s.get("enum")).contains(inst)) {
            out.add(ptr + ": not in enum");
        }
        if (s.containsKey("allOf")) {
            for (Object sub : CanonicalJson.asList(s.get("allOf"))) {
                check(sub, resId, inst, ptr, out);
            }
        }
        if (inst instanceof Map<?, ?> obj) {
            for (Object r : CanonicalJson.asList(s.get("required"))) {
                if (!obj.containsKey(r)) {
                    out.add(ptr + ": missing required " + r);
                }
            }
            Map<String, Object> props = s.get("properties") == null ? Map.of() : CanonicalJson.asMap(s.get("properties"));
            for (Map.Entry<?, ?> e : obj.entrySet()) {
                String key = String.valueOf(e.getKey());
                if (props.containsKey(key)) {
                    check(props.get(key), resId, e.getValue(), ptr + "/" + key, out);
                } else if (Boolean.FALSE.equals(s.get("additionalProperties"))) {
                    out.add(ptr + "/" + key + ": additional property not allowed");
                }
            }
        }
        if (inst instanceof List<?> arr && s.containsKey("items")) {
            for (int i = 0; i < arr.size(); i++) {
                check(s.get("items"), resId, arr.get(i), ptr + "/" + i, out);
            }
        }
    }

    private static boolean typeOk(Object type, Object inst) {
        if (type instanceof List<?> l) {
            return l.stream().anyMatch(t -> typeOk(t, inst));
        }
        return switch ((String) type) {
            case "string" -> inst instanceof String;
            case "integer" -> inst instanceof Integer || inst instanceof Long || inst instanceof java.math.BigInteger;
            case "number" -> inst instanceof Number;
            case "boolean" -> inst instanceof Boolean;
            case "object" -> inst instanceof Map;
            case "array" -> inst instanceof List;
            case "null" -> inst == null;
            default -> true;
        };
    }

    private static String kind(Object o) {
        return o == null ? "null" : o instanceof Map ? "object" : o instanceof List ? "array" : o.getClass().getSimpleName();
    }
}
