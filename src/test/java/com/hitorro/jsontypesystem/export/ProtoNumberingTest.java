package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtoNumberingTest {

    private static FieldDescriptor f(String name) {
        return new FieldDescriptor(name, "core_string", "string", false, false, false, List.of(), null, List.of());
    }

    private static TypeDescriptor type(String... fields) {
        List<FieldDescriptor> fs = new java.util.ArrayList<>();
        for (String n : fields) {
            fs.add(f(n));
        }
        return new TypeDescriptor(1, "thing", null, null, null, false, null, fs, Map.of(), "c", "h", "r");
    }

    private static String run(ProtoExporter ex, TypeDescriptor d) {
        return ex.export(d, new ExportContext(Map.of(d.name(), d), ExportOptions.defaults(), new ExportReport()));
    }

    @Test
    void defaultNumberingFollowsDeclarationOrder() {
        String p = run(new ProtoExporter(), type("a", "b", "c"));
        assertTrue(p.contains("optional string a = 1;"));
        assertTrue(p.contains("optional string c = 3;"));
    }

    @Test
    void numbersSurviveRemovalAndReorderAndNewFieldGetsMaxPlusOne() {
        Map<String, Map<String, Integer>> numbers = new TreeMap<>();
        run(new ProtoExporter(numbers), type("a", "b", "c"));
        assertEquals(Map.of("a", 1, "b", 2, "c", 3), numbers.get("thing"));

        // remove b, reorder, add d
        String p = run(new ProtoExporter(numbers), type("c", "a", "d"));
        assertTrue(p.contains("optional string a = 1;"), p);
        assertTrue(p.contains("optional string c = 3;"), p);
        assertTrue(p.contains("optional string d = 4;"), p);
        assertEquals(4, numbers.get("thing").get("d"));
        assertEquals(2, numbers.get("thing").get("b"), "a removed field's number stays reserved");
    }

    @Test
    void reservedRangeIsSkipped() {
        Map<String, Map<String, Integer>> numbers = new TreeMap<>();
        numbers.put("thing", new TreeMap<>(Map.of("x", 18999)));
        run(new ProtoExporter(numbers), type("x", "y"));
        assertEquals(20000, numbers.get("thing").get("y"));
    }
}
