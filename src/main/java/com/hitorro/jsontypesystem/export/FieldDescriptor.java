package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One field of a type. {@code type} is the canonical name of the referenced type (the config file
 * stem, e.g. {@code core_string}); {@code primitive} is that type's primitive name ({@code string},
 * {@code long}, {@code date}, ...) or null when it is a composite. A computed field is one with a
 * {@code dynamic} block; {@code derivedFrom} lists its input fields (leading {@code .} removed).
 */
public record FieldDescriptor(String name, String type, String primitive, boolean vector, boolean i18n,
                              boolean computed, List<String> derivedFrom, String mapper,
                              List<GroupDescriptor> groups) {

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("type", type);
        if (primitive != null) {
            m.put("primitive", primitive);
        }
        m.put("vector", vector);
        m.put("i18n", i18n);
        m.put("computed", computed);
        if (computed) {
            m.put("derivedFrom", derivedFrom);
            if (mapper != null) {
                m.put("mapper", mapper);
            }
        }
        List<Object> gs = new ArrayList<>();
        for (GroupDescriptor g : groups) {
            gs.add(g.toMap());
        }
        m.put("groups", gs);
        return m;
    }

    static FieldDescriptor fromMap(Map<String, Object> m) {
        List<String> from = new ArrayList<>();
        for (Object o : CanonicalJson.asList(m.get("derivedFrom"))) {
            from.add(String.valueOf(o));
        }
        List<GroupDescriptor> gs = new ArrayList<>();
        for (Object o : CanonicalJson.asList(m.get("groups"))) {
            gs.add(GroupDescriptor.fromMap(CanonicalJson.asMap(o)));
        }
        return new FieldDescriptor((String) m.get("name"), (String) m.get("type"), (String) m.get("primitive"),
                Boolean.TRUE.equals(m.get("vector")), Boolean.TRUE.equals(m.get("i18n")),
                Boolean.TRUE.equals(m.get("computed")), from, (String) m.get("mapper"), gs);
    }
}
