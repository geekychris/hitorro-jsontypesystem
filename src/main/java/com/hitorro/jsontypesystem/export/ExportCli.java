package com.hitorro.jsontypesystem.export;

import com.hitorro.jsontypesystem.export.DescriptorChange.Kind;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Command line for the type export. The configuration directory is selected the usual way
 * ({@code -DHT_BIN=...} or the {@code HT_BIN} environment variable).
 *
 * <pre>
 * export --format {descriptor,jsonschema,avro,proto} (--type NAME ... | --all) --out DIR
 *        [--revision REV] [--bundle] [--include-computed] [--proto-numbers FILE] [--kinds a,b]
 * diff OLD NEW [--fail-on breaking|additive|any] [--json]     (OLD/NEW: descriptor file or directory)
 * </pre>
 *
 * Exit codes: export 0 ok / 2 error; diff 0 nothing at or above {@code --fail-on} / 1 at or above / 2 error.
 */
public final class ExportCli {

    private ExportCli() {
    }

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length == 0) {
                err.println("usage: export --format F (--type NAME|--all) --out DIR | diff OLD NEW");
                return 2;
            }
            String[] rest = Arrays.copyOfRange(args, 1, args.length);
            return switch (args[0]) {
                case "export" -> export(rest, out, err);
                case "diff" -> diff(rest, out, err);
                default -> {
                    err.println("unknown command '" + args[0] + "' (expected export or diff)");
                    yield 2;
                }
            };
        } catch (IllegalArgumentException | IOException | tools.jackson.core.JacksonException e) {
            err.println("error: " + e.getMessage());
            return 2;
        }
    }

    private static int export(String[] a, PrintStream out, PrintStream err) throws IOException {
        String format = null;
        Path outDir = null;
        boolean all = false;
        List<String> types = new ArrayList<>();
        ExportOptions opts = ExportOptions.defaults();
        for (int i = 0; i < a.length; i++) {
            switch (a[i]) {
                case "--format" -> format = value(a, ++i);
                case "--type" -> types.add(value(a, ++i));
                case "--all" -> all = true;
                case "--out" -> outDir = Path.of(value(a, ++i));
                case "--revision" -> opts = opts.withRevision(value(a, ++i));
                case "--bundle" -> opts = opts.withBundle(true);
                case "--include-computed" -> opts = opts.withIncludeComputed(true);
                case "--proto-numbers" -> opts = opts.withProtoNumbers(Path.of(value(a, ++i)));
                case "--kinds" -> opts = opts.withKinds(new LinkedHashSet<>(Arrays.asList(value(a, ++i).split(","))));
                default -> throw new IllegalArgumentException("unknown option '" + a[i] + "'");
            }
        }
        if (format == null || outDir == null || (!all && types.isEmpty())) {
            throw new IllegalArgumentException("export needs --format, --out and --type NAME or --all");
        }
        if (all) {
            types = TypeDescriptorBuilder.discoverTypeNames();
            if (types.isEmpty()) {
                throw new IllegalArgumentException("no types found under $HT_BIN/config/types");
            }
        }
        ExportReport report = new ExportReport();
        List<Path> written = TypeExporterApi.export(types, format, outDir, opts, report);
        for (String w : report.warnings()) {
            err.println("warning: " + w);
        }
        out.println("wrote " + written.size() + " files to " + outDir);
        return 0;
    }

    private static int diff(String[] a, PrintStream out, PrintStream err) throws IOException {
        List<String> paths = new ArrayList<>();
        Kind failOn = Kind.BREAKING;
        boolean json = false;
        for (int i = 0; i < a.length; i++) {
            switch (a[i]) {
                case "--fail-on" -> failOn = switch (value(a, ++i)) {
                    case "breaking" -> Kind.BREAKING;
                    case "additive" -> Kind.ADDITIVE;
                    case "any" -> Kind.PROJECTION_ONLY;
                    default -> throw new IllegalArgumentException("--fail-on expects breaking, additive or any");
                };
                case "--json" -> json = true;
                default -> paths.add(a[i]);
            }
        }
        if (paths.size() != 2) {
            throw new IllegalArgumentException("diff needs OLD and NEW");
        }
        List<DescriptorChange> changes = DescriptorDiff.compareAll(load(Path.of(paths.get(0))), load(Path.of(paths.get(1))));
        if (json) {
            out.print(DescriptorDiff.toJson(changes));
        } else {
            changes.forEach(c -> out.println(c));
        }
        Kind worst = DescriptorDiff.highest(changes);
        return worst != null && worst.compareTo(failOn) >= 0 ? 1 : 0;
    }

    private static String value(String[] a, int i) {
        if (i >= a.length) {
            throw new IllegalArgumentException("missing value for " + a[i - 1]);
        }
        return a[i];
    }

    private static Map<String, TypeDescriptor> load(Path p) throws IOException {
        Map<String, TypeDescriptor> m = new TreeMap<>();
        if (Files.isDirectory(p)) {
            try (Stream<Path> s = Files.list(p)) {
                for (Path f : (Iterable<Path>) s.filter(x -> x.getFileName().toString().endsWith(TypeExporterApi.DESCRIPTOR_EXTENSION)).sorted()::iterator) {
                    TypeDescriptor d = TypeDescriptor.fromJson(Files.readString(f, StandardCharsets.UTF_8));
                    m.put(d.name(), d);
                }
            }
        } else {
            TypeDescriptor d = TypeDescriptor.fromJson(Files.readString(p, StandardCharsets.UTF_8));
            m.put(d.name(), d);
        }
        return m;
    }
}
