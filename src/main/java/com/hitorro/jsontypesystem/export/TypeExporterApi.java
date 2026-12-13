package com.hitorro.jsontypesystem.export;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Library entry point of the type export (HITORRO-73): load descriptors through
 * {@code JsonTypeSystem} (so {@code HT_BIN} selects the config) and write one file per type plus
 * {@code _manifest.json}. All rendering happens before the first byte is written, so a failure writes nothing.
 */
public final class TypeExporterApi {
    public static final String FORMAT_DESCRIPTOR = "descriptor";
    public static final String DESCRIPTOR_EXTENSION = ".descriptor.json";
    public static final String MANIFEST = "_manifest.json";
    public static final String REPORT = "_report.json";

    private TypeExporterApi() {
    }

    /** Descriptors for the named types and, transitively, every composite type they reference, keyed by name. */
    public static Map<String, TypeDescriptor> describe(Collection<String> typeNames, ExportOptions opts, ExportReport report) {
        Map<String, TypeDescriptor> out = new TreeMap<>();
        Deque<String> todo = new ArrayDeque<>();
        List<String> roots = new ArrayList<>();
        for (String n : typeNames) {
            String c = TypeDescriptorBuilder.canonicalName(n);
            roots.add(c);
            todo.add(c);
        }
        while (!todo.isEmpty()) {
            String name = todo.poll();
            if (out.containsKey(name)) {
                continue;
            }
            TypeDescriptor d;
            try {
                d = TypeDescriptorBuilder.build(name, opts);
            } catch (IllegalArgumentException e) {
                if (roots.contains(name)) {
                    throw e;
                }
                report.warn("referenced type '" + name + "' could not be loaded");
                continue;
            }
            out.put(name, d);
            for (FieldDescriptor f : d.fields()) {
                if (f.primitive() == null) {
                    todo.add(f.type());
                }
            }
        }
        return out;
    }

    /**
     * Writes the export and returns the files written, in sorted order. {@code format} is
     * {@code descriptor}, {@code jsonschema}, {@code avro} or {@code proto}.
     */
    public static List<Path> export(Collection<String> typeNames, String format, Path outDir, ExportOptions opts,
                                    ExportReport report) throws IOException {
        Map<String, String> files = render(typeNames, format, opts, report);
        Map<String, Object> manifest = manifest(format, opts, files, report);
        files.put(MANIFEST, CanonicalJson.pretty(manifest));
        if (!report.warnings().isEmpty()) {
            files.put(REPORT, CanonicalJson.pretty(Map.of("warnings", report.warnings())));
        }
        Files.createDirectories(outDir);
        List<Path> written = new ArrayList<>();
        for (Map.Entry<String, String> e : new TreeMap<>(files).entrySet()) {
            written.add(write(outDir.resolve(e.getKey()), e.getValue()));
        }
        return written;
    }

    /** File name to content for the export, without writing anything. */
    public static Map<String, String> render(Collection<String> typeNames, String format, ExportOptions opts,
                                             ExportReport report) throws IOException {
        Map<String, TypeDescriptor> all = describe(typeNames, opts, report);
        TreeSet<String> requested = new TreeSet<>();
        for (String n : typeNames) {
            requested.add(TypeDescriptorBuilder.canonicalName(n));
        }
        ExportContext ctx = new ExportContext(all, opts, report);
        Map<String, String> files = new LinkedHashMap<>();
        switch (format) {
            case FORMAT_DESCRIPTOR -> {
                for (String n : requested) {
                    files.put(n + DESCRIPTOR_EXTENSION, all.get(n).toJson());
                }
            }
            case "jsonschema" -> {
                JsonSchemaExporter ex = new JsonSchemaExporter();
                if (opts.bundle()) {
                    files.put(JsonSchemaExporter.BUNDLE_ID, ex.exportBundle(all.values(), ctx));
                } else {
                    // Schemas $ref each other by file name, so write the referenced types too.
                    for (TypeDescriptor d : all.values()) {
                        files.put(d.name() + ex.extension(), ex.export(d, ctx));
                    }
                }
            }
            case "avro" -> {
                AvroExporter ex = new AvroExporter();
                for (String n : requested) {
                    files.put(n + ex.extension(), ex.export(all.get(n), ctx));
                }
            }
            case "proto" -> {
                Map<String, Map<String, Integer>> numbers = readNumbers(opts.protoNumbersFile());
                ProtoExporter ex = new ProtoExporter(numbers);
                for (String n : requested) {
                    files.put(n + ex.extension(), ex.export(all.get(n), ctx));
                }
                if (opts.protoNumbersFile() != null) {
                    files.put("\u0000numbers", CanonicalJson.pretty(numbers));
                }
            }
            default -> throw new IllegalArgumentException("unknown format '" + format
                    + "' (expected descriptor, jsonschema, avro or proto)");
        }
        String numbersContent = files.remove("\u0000numbers");
        if (numbersContent != null) {
            write(opts.protoNumbersFile(), numbersContent);
        }
        return files;
    }

    private static Map<String, Object> manifest(String format, ExportOptions opts, Map<String, String> files,
                                                ExportReport report) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("descriptorVersion", TypeDescriptor.VERSION);
        m.put("format", format);
        m.put("sourceRevision", opts.sourceRevision());
        List<Object> entries = new ArrayList<>();
        for (String file : new TreeSet<>(files.keySet())) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("file", file);
            e.put("sha256", CanonicalJson.sha256(files.get(file)));
            entries.add(e);
        }
        m.put("files", entries);
        return m;
    }

    private static Map<String, Map<String, Integer>> readNumbers(Path file) throws IOException {
        Map<String, Map<String, Integer>> out = new TreeMap<>();
        if (file == null || !Files.exists(file)) {
            return out;
        }
        Map<String, Object> raw = CanonicalJson.asMap(CanonicalJson.parse(Files.readString(file, StandardCharsets.UTF_8)));
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            Map<String, Integer> fields = new TreeMap<>();
            for (Map.Entry<String, Object> f : CanonicalJson.asMap(e.getValue()).entrySet()) {
                fields.put(f.getKey(), ((Number) f.getValue()).intValue());
            }
            out.put(e.getKey(), fields);
        }
        return out;
    }

    private static Path write(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return target;
    }
}
