package com.hitorro.jsontypesystem.export;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The fields a projection kind emits for a type: field name to the groups of that field the kind's
 * predicate accepted. Fields with no accepted group are absent. Field order is declaration order.
 */
public record ProjectionSelection(String kind, Map<String, List<GroupDescriptor>> fields) {

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<GroupDescriptor>> e : fields.entrySet()) {
            List<Object> gs = new ArrayList<>();
            for (GroupDescriptor g : e.getValue()) {
                gs.add(g.toMap());
            }
            out.put(e.getKey(), gs);
        }
        return out;
    }

    static ProjectionSelection fromMap(String kind, Map<String, Object> m) {
        Map<String, List<GroupDescriptor>> fields = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : m.entrySet()) {
            List<GroupDescriptor> gs = new ArrayList<>();
            for (Object o : CanonicalJson.asList(e.getValue())) {
                gs.add(GroupDescriptor.fromMap(CanonicalJson.asMap(o)));
            }
            fields.put(e.getKey(), gs);
        }
        return new ProjectionSelection(kind, fields);
    }
}
