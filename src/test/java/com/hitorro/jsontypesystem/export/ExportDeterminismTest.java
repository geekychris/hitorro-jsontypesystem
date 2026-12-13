package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ExportDeterminismTest {
    private static final List<String> FORMATS = List.of("descriptor", "jsonschema", "avro", "proto");

    @Test
    void repeatedAndReorderedExportsAreByteIdentical() throws IOException {
        ExportOptions o = ExportTestSupport.opts();
        List<String> types = TypeDescriptorBuilder.discoverTypeNames();
        List<String> reversed = new ArrayList<>(types);
        Collections.reverse(reversed);
        for (String format : FORMATS) {
            Map<String, String> a = TypeExporterApi.render(types, format, o, new ExportReport());
            Map<String, String> b = TypeExporterApi.render(reversed, format, o, new ExportReport());
            assertEquals(new TreeMap<>(a), new TreeMap<>(b), format);
            assertEquals(a.keySet().stream().sorted().toList(), a.keySet().stream().toList(), format + ": sorted file order");
        }
    }

    @Test
    void revisionChangesDescriptorBytesButNotContentHash() throws IOException {
        ExportOptions o = ExportTestSupport.opts();
        Map<String, String> a = TypeExporterApi.render(List.of("demo_ticket"), "descriptor", o, new ExportReport());
        Map<String, String> b = TypeExporterApi.render(List.of("demo_ticket"), "descriptor", o.withRevision("9f2c1d"), new ExportReport());
        assertNotEquals(a.get("demo_ticket.descriptor.json"), b.get("demo_ticket.descriptor.json"));
        assertEquals(TypeDescriptor.fromJson(a.get("demo_ticket.descriptor.json")).contentHash(),
                TypeDescriptor.fromJson(b.get("demo_ticket.descriptor.json")).contentHash());
    }

    @Test
    void outputHasNoTimestampsOrAbsolutePaths() throws IOException {
        ExportOptions o = ExportTestSupport.opts();
        Pattern timestamp = Pattern.compile("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}");
        String cwd = System.getProperty("user.dir");
        String home = System.getProperty("user.home");
        for (String format : FORMATS) {
            for (Map.Entry<String, String> e : TypeExporterApi.render(TypeDescriptorBuilder.discoverTypeNames(), format, o, new ExportReport()).entrySet()) {
                String s = e.getValue();
                assertFalse(timestamp.matcher(s).find(), e.getKey());
                assertFalse(s.contains(cwd) || s.contains(home) || s.contains(System.getProperty("java.io.tmpdir")), e.getKey());
                assertFalse(s.contains("\r"), e.getKey());
                assertEquals('\n', s.charAt(s.length() - 1), e.getKey());
            }
        }
    }
}
