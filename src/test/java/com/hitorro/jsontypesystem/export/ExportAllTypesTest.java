package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every type of the configured fixture (golden-config unless HT_BIN points at a hitorro-all checkout). */
class ExportAllTypesTest {

    private static final List<String> TYPES = TypeDescriptorBuilder.discoverTypeNames();

    private static Map<String, String> render(String format, ExportReport report) throws IOException {
        return TypeExporterApi.render(TYPES, format, ExportTestSupport.opts(), report);
    }

    @Test
    void fixtureHasTypes() {
        ExportTestSupport.opts();
        assertTrue(TYPES.size() >= 30, "types: " + TYPES);
    }

    @Test
    void descriptorForEveryType() throws IOException {
        ExportReport r = new ExportReport();
        Map<String, String> files = render("descriptor", r);
        assertEquals(TYPES.size(), files.size());
        for (String t : TYPES) {
            TypeDescriptor d = TypeDescriptor.fromJson(files.get(t + ".descriptor.json"));
            assertEquals(t, d.name());
        }
        assertOnlyDanglingTypeWarnings(r);
    }

    @Test
    void jsonSchemaForEveryTypeWithResolvingRefs() throws IOException {
        ExportReport r = new ExportReport();
        Map<String, String> files = render("jsonschema", r);
        assertEquals(TYPES.size(), files.size());
        Matcher m = Pattern.compile("\"\\$ref\": \"([^\"]+)\"").matcher("");
        for (Map.Entry<String, String> e : files.entrySet()) {
            Map<String, Object> schema = CanonicalJson.asMap(CanonicalJson.parse(e.getValue()));
            assertEquals(JsonSchemaExporter.DIALECT, schema.get("$schema"));
            assertEquals(e.getKey(), schema.get("$id"));
            m.reset(e.getValue());
            while (m.find()) {
                assertTrue(files.containsKey(m.group(1)), e.getKey() + " refs missing " + m.group(1));
            }
        }
        assertOnlyDanglingTypeWarnings(r);
    }

    @Test
    void computedFieldsAreReadOnlyWithDerivedInputs() throws IOException {
        Map<String, Object> schema = CanonicalJson.asMap(CanonicalJson.parse(render("jsonschema", new ExportReport()).get("core_mlselem.schema.json")));
        Map<String, Object> seg = CanonicalJson.asMap(CanonicalJson.asMap(schema.get("properties")).get("segmented"));
        assertEquals(true, seg.get("readOnly"));
        assertEquals(List.of("segmented_span", "clean"), CanonicalJson.asMap(seg.get("x-hitorro-derived")).get("inputs"));
        Map<String, Object> text = CanonicalJson.asMap(CanonicalJson.asMap(schema.get("properties")).get("text"));
        assertFalse(text.containsKey("readOnly"));
    }

    @Test
    void avroForEveryTypeParsesWithNullableFieldsAndNullDefault() throws IOException {
        ExportReport r = new ExportReport();
        for (Map.Entry<String, String> e : render("avro", r).entrySet()) {
            Object parsed = CanonicalJson.parse(e.getValue());
            if (!(parsed instanceof Map<?, ?> pm && "record".equals(pm.get("type")))) {
                assertTrue(parsed instanceof String || parsed instanceof Map, e.getKey());   // a primitive type
                continue;
            }
            Set<String> names = new HashSet<>();
            checkRecord(CanonicalJson.asMap(parsed), names, e.getKey());
        }
        assertOnlyDanglingTypeWarnings(r);
    }

    private static void checkRecord(Map<String, Object> rec, Set<String> names, String where) {
        assertEquals("record", rec.get("type"), where);
        assertTrue(names.add((String) rec.get("name")), where + ": record defined twice " + rec.get("name"));
        assertTrue(rec.containsKey("name") && rec.containsKey("fields"), where);
        for (Object o : CanonicalJson.asList(rec.get("fields"))) {
            Map<String, Object> f = CanonicalJson.asMap(o);
            List<Object> union = CanonicalJson.asList(f.get("type"));
            assertEquals("null", union.get(0), where + "." + f.get("name"));
            assertTrue(f.containsKey("default") && f.get("default") == null, where + "." + f.get("name"));
            Object t = union.get(1);
            if (t instanceof Map<?, ?> tm && "array".equals(tm.get("type")) && tm.get("items") instanceof Map<?, ?> im
                    && "record".equals(im.get("type"))) {
                checkRecord(CanonicalJson.asMap(im), names, where);
            } else if (t instanceof Map<?, ?> tm && "record".equals(tm.get("type"))) {
                checkRecord(CanonicalJson.asMap(tm), names, where);
            }
        }
    }

    @Test
    void protoForEveryTypeHasUniqueNumbersAndValidIdentifiers() throws IOException {
        ExportReport r = new ExportReport();
        Pattern field = Pattern.compile("^  (?:optional |repeated )?([A-Za-z0-9_.]+) ([A-Za-z_][A-Za-z0-9_]*) = (\\d+);$");
        for (Map.Entry<String, String> e : render("proto", r).entrySet()) {
            String p = e.getValue();
            assertTrue(p.startsWith("syntax = \"proto3\";"), e.getKey());
            assertEquals(count(p, '{'), count(p, '}'), e.getKey());
            Set<Integer> numbers = new HashSet<>();
            List<String> bad = new ArrayList<>();
            for (String line : p.split("\n")) {
                if (line.startsWith("message ")) {
                    numbers.clear();
                    assertTrue(line.matches("message [A-Z][A-Za-z0-9]* \\{"), line);
                } else if (line.startsWith("  ")) {
                    Matcher m = field.matcher(line);
                    if (m.matches()) {
                        assertTrue(numbers.add(Integer.parseInt(m.group(3))), e.getKey() + ": duplicate number in " + line);
                    } else {
                        bad.add(line);
                    }
                }
            }
            assertEquals(List.of(), bad, e.getKey());
        }
        assertOnlyDanglingTypeWarnings(r);
    }

    @Test
    void protoMapsDatesToTimestampAndArraysToRepeated() throws IOException {
        String p = render("proto", new ExportReport()).get("demo_ticket.proto");
        assertTrue(p.contains("import \"google/protobuf/timestamp.proto\";"));
        assertTrue(p.contains("google.protobuf.Timestamp due_date = "));
        assertTrue(p.contains("repeated string tags = "));
        assertTrue(p.contains("message CoreMls {"), "referenced composites are defined in the same file");
    }

    /**
     * The golden-config dm_* types reference core_text and core_identifier, which have no config file. That is
     * a property of the fixture: the export must warn about exactly those and nothing else.
     */
    private static void assertOnlyDanglingTypeWarnings(ExportReport r) {
        for (String w : r.warnings()) {
            assertTrue(w.contains("core_text") || w.contains("core_identifier"), "unexpected warning: " + w);
            assertFalse(TYPES.contains("core_text") || TYPES.contains("core_identifier"));
        }
    }

    private static int count(String s, char c) {
        return (int) s.chars().filter(x -> x == c).count();
    }
}
