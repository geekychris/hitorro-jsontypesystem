package com.hitorro.jsontypesystem.export;

import com.hitorro.jsontypesystem.testsupport.HtTestConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

final class ExportTestSupport {
    /** The nine kinds ProjectionKindRegistry registers itself; other tests register throwaway kinds in the same JVM. */
    static final Set<String> KINDS = Set.of("index", "enrich", "remove", "redact", "validate", "fingerprint",
            "materialize", "i18n", "vectorize");

    static final List<String> DEMO_TYPES = List.of("demo_ticket", "demo_article", "demo_person", "demo_product",
            "demo_event", "demo_recipe", "demo_document", "demo_property");

    private ExportTestSupport() {
    }

    static ExportOptions opts() {
        HtTestConfig.assumeCoreTypes();
        return ExportOptions.defaults().withKinds(KINDS);
    }

    static String resource(String path) {
        try (InputStream in = ExportTestSupport.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("missing test resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
