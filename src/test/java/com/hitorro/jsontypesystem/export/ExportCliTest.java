package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportCliTest {
    @TempDir Path tmp;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        return ExportCli.run(args, new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private static List<String> names(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static Map<String, String> contents(Path dir) throws IOException {
        Map<String, String> m = new TreeMap<>();
        for (String n : names(dir)) {
            m.put(n, Files.readString(dir.resolve(n)));
        }
        return m;
    }

    @Test
    void allWritesOneFilePerTypePlusManifest() throws IOException {
        ExportTestSupport.opts();
        int types = TypeDescriptorBuilder.discoverTypeNames().size();
        for (String format : List.of("descriptor", "jsonschema", "avro", "proto")) {
            Path dir = tmp.resolve(format);
            assertEquals(0, run("export", "--format", format, "--all", "--out", dir.toString(), "--kinds", "index,enrich"), err.toString());
            List<String> files = names(dir);
            assertEquals(types + 1, files.stream().filter(f -> !f.equals("_report.json")).count(), format + " " + files);
            assertTrue(files.contains("_manifest.json"));
            assertTrue(files.contains("demo_ticket" + switch (format) {
                case "descriptor" -> ".descriptor.json";
                case "jsonschema" -> ".schema.json";
                case "avro" -> ".avsc";
                default -> ".proto";
            }));
        }
    }

    @Test
    void typeWritesThatTypeAndItsSchemaClosure() throws IOException {
        ExportTestSupport.opts();
        Path dir = tmp.resolve("one");
        assertEquals(0, run("export", "--format", "avro", "--type", "demo_ticket", "--out", dir.toString(), "--revision", "abc"));
        assertEquals(List.of("_manifest.json", "demo_ticket.avsc"), names(dir));
        assertTrue(Files.readString(dir.resolve("_manifest.json")).contains("\"sourceRevision\": \"abc\""));

        Path js = tmp.resolve("js");
        assertEquals(0, run("export", "--format", "jsonschema", "--type", "demo_ticket", "--out", js.toString()));
        assertTrue(names(js).contains("core_mls.schema.json"), "referenced schemas are written so $refs resolve");
    }

    @Test
    void unknownTypeFailsAndWritesNothing() throws IOException {
        ExportTestSupport.opts();
        Path dir = tmp.resolve("none");
        assertEquals(2, run("export", "--format", "proto", "--type", "demo_ticket", "--type", "no_such_type", "--out", dir.toString()));
        assertTrue(err.toString().contains("no_such_type"));
        assertFalse(Files.exists(dir));
    }

    @Test
    void badArgumentsExitNonZero() {
        assertEquals(2, run());
        assertEquals(2, run("export", "--format", "avro"));
        assertEquals(2, run("export", "--format", "yaml", "--all", "--out", tmp.resolve("x").toString()));
        assertEquals(2, run("frobnicate"));
    }

    @Test
    void rerunsAreByteIdentical() throws IOException {
        ExportTestSupport.opts();
        Path a = tmp.resolve("a");
        Path b = tmp.resolve("b");
        for (Path p : List.of(a, b)) {
            assertEquals(0, run("export", "--format", "jsonschema", "--all", "--out", p.toString(), "--revision", "r1"));
        }
        assertEquals(contents(a), contents(b));
    }

    @Test
    void diffExitCodes() throws IOException {
        String base = ExportTestSupport.resource("diff-fixtures/base.descriptor.json");
        Path oldDir = Files.createDirectories(tmp.resolve("old"));
        Path same = Files.createDirectories(tmp.resolve("same"));
        Path additive = Files.createDirectories(tmp.resolve("additive"));
        Path breaking = Files.createDirectories(tmp.resolve("breaking"));
        Files.writeString(oldDir.resolve("demo_thing.descriptor.json"), base);
        Files.writeString(same.resolve("demo_thing.descriptor.json"), base.replace("rev-1", "rev-2"));
        Files.writeString(additive.resolve("demo_thing.descriptor.json"), base);
        Files.writeString(additive.resolve("demo_other.descriptor.json"), base.replace("demo_thing", "demo_other"));
        Files.writeString(breaking.resolve("demo_thing.descriptor.json"), base.replace("\"vector\": true", "\"vector\": false"));

        assertEquals(0, run("diff", oldDir.toString(), same.toString()));
        assertEquals("", out.toString());
        assertEquals(0, run("diff", oldDir.toString(), additive.toString()));
        assertTrue(out.toString().contains("ADDITIVE demo_other"));
        assertEquals(1, run("diff", oldDir.toString(), additive.toString(), "--fail-on", "additive"));
        assertEquals(1, run("diff", oldDir.toString(), breaking.toString()));
        assertEquals(1, run("diff", oldDir.resolve("demo_thing.descriptor.json").toString(), breaking.resolve("demo_thing.descriptor.json").toString(), "--json"));
        assertEquals(2, run("diff", oldDir.toString(), tmp.resolve("missing").toString()));
        assertEquals(2, run("diff", oldDir.toString()));
    }

    @Test
    void protoNumbersFileIsReadAndUpdated() throws IOException {
        ExportTestSupport.opts();
        Path numbers = tmp.resolve("numbers.json");
        Files.writeString(numbers, "{\"demo_ticket\": {\"status\": 40}}");
        assertEquals(0, run("export", "--format", "proto", "--type", "demo_ticket", "--out", tmp.resolve("p").toString(), "--proto-numbers", numbers.toString()));
        String proto = Files.readString(tmp.resolve("p/demo_ticket.proto"));
        assertTrue(proto.contains("optional string status = 40;"), proto);
        assertTrue(Files.readString(numbers).contains("\"status\": 40"));
        assertTrue(Files.readString(numbers).contains("\"ticket_number\""));
    }
}
