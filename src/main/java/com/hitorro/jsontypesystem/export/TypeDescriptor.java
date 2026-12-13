package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stable, versioned description of one JVS type (HITORRO-73). {@code fields} is the effective field
 * list: supertype fields first, in declaration order. {@code contentHash} covers everything except
 * {@code sourceRevision}, {@code configHash} and itself, so it changes only when the described shape
 * changes. {@code configHash} fingerprints the raw config of the type and its supertype chain;
 * {@code sourceRevision} is a caller-supplied label (e.g. a git sha).
 */
public record TypeDescriptor(int descriptorVersion, String name, String description, String superType,
                             String primitive, boolean fetchLang, String indexSeeker,
                             List<FieldDescriptor> fields, Map<String, ProjectionSelection> projections,
                             String configHash, String contentHash, String sourceRevision) {

    public static final int VERSION = 1;

    public boolean isPrimitive() {
        return primitive != null;
    }

    public FieldDescriptor field(String fieldName) {
        for (FieldDescriptor f : fields) {
            if (f.name().equals(fieldName)) {
                return f;
            }
        }
        return null;
    }

    /** Descriptor as a map in the fixed property order. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = hashedMap();
        m.put("configHash", configHash);
        m.put("contentHash", contentHash);
        m.put("sourceRevision", sourceRevision);
        return m;
    }

    /** The part {@code contentHash} is computed over. */
    Map<String, Object> hashedMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("descriptorVersion", descriptorVersion);
        m.put("name", name);
        if (description != null && !description.isEmpty()) {
            m.put("description", description);
        }
        if (superType != null) {
            m.put("super", superType);
        }
        if (primitive != null) {
            m.put("primitive", primitive);
        }
        m.put("fetchLang", fetchLang);
        if (indexSeeker != null) {
            m.put("indexSeeker", indexSeeker);
        }
        List<Object> fs = new ArrayList<>();
        for (FieldDescriptor f : fields) {
            fs.add(f.toMap());
        }
        m.put("fields", fs);
        Map<String, Object> ps = new LinkedHashMap<>();
        for (ProjectionSelection p : projections.values()) {
            ps.put(p.kind(), p.toMap());
        }
        m.put("projections", ps);
        return m;
    }

    public String toJson() {
        return CanonicalJson.pretty(toMap());
    }

    public TypeDescriptor withSourceRevision(String revision) {
        return new TypeDescriptor(descriptorVersion, name, description, superType, primitive, fetchLang,
                indexSeeker, fields, projections, configHash, contentHash, revision);
    }

    public static TypeDescriptor fromJson(String json) {
        Map<String, Object> m = CanonicalJson.asMap(CanonicalJson.parse(json));
        Object v = m.get("descriptorVersion");
        if (!(v instanceof Number n) || n.intValue() != VERSION) {
            throw new IllegalArgumentException("unsupported descriptorVersion " + v + " (this library reads " + VERSION + ")");
        }
        List<FieldDescriptor> fs = new ArrayList<>();
        for (Object o : CanonicalJson.asList(m.get("fields"))) {
            fs.add(FieldDescriptor.fromMap(CanonicalJson.asMap(o)));
        }
        Map<String, ProjectionSelection> ps = new LinkedHashMap<>();
        Map<String, Object> pm = m.get("projections") == null ? Map.of() : CanonicalJson.asMap(m.get("projections"));
        for (Map.Entry<String, Object> e : pm.entrySet()) {
            ps.put(e.getKey(), ProjectionSelection.fromMap(e.getKey(), CanonicalJson.asMap(e.getValue())));
        }
        return new TypeDescriptor(VERSION, (String) m.get("name"), (String) m.get("description"),
                (String) m.get("super"), (String) m.get("primitive"), Boolean.TRUE.equals(m.get("fetchLang")),
                (String) m.get("indexSeeker"), fs, ps, (String) m.get("configHash"),
                (String) m.get("contentHash"), (String) m.get("sourceRevision"));
    }
}
