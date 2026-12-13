package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One {@code groups} entry of a field: which projection kind uses it ({@code name}), how, and under which tags. */
public record GroupDescriptor(String name, String method, List<String> tags, boolean isDefault) {

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        if (method != null) {
            m.put("method", method);
        }
        m.put("tags", tags);
        m.put("isDefault", isDefault);
        return m;
    }

    static GroupDescriptor fromMap(Map<String, Object> m) {
        List<String> tags = new ArrayList<>();
        for (Object t : CanonicalJson.asList(m.get("tags"))) {
            tags.add(String.valueOf(t));
        }
        return new GroupDescriptor((String) m.get("name"), (String) m.get("method"), tags,
                Boolean.TRUE.equals(m.get("isDefault")));
    }
}
