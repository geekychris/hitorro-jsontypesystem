package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** descriptor to JSON Schema to the demo documents: valid ones pass, deliberately broken ones fail where expected. */
class JsonSchemaRoundTripTest {
    private static final String DOCS = "demo-docs/";

    private static MinimalSchemaValidator validator(boolean bundle) throws IOException {
        Map<String, String> files = TypeExporterApi.render(ExportTestSupport.DEMO_TYPES, "jsonschema",
                ExportTestSupport.opts().withBundle(bundle), new ExportReport());
        Map<String, Object> resources = new HashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            resources.put(e.getKey(), CanonicalJson.parse(e.getValue()));
        }
        if (bundle) {
            for (String t : ExportTestSupport.DEMO_TYPES) {
                resources.put(t, CanonicalJson.parse("{\"$ref\":\"" + JsonSchemaExporter.BUNDLE_ID + "#/$defs/" + t + "\"}"));
            }
        }
        return new MinimalSchemaValidator(resources);
    }

    private static Object doc(String type, String name) {
        return CanonicalJson.parse(ExportTestSupport.resource(DOCS + type + "/" + name + ".json"));
    }

    @Test
    void validDemoDocumentsPassForEveryDemoType() throws IOException {
        MinimalSchemaValidator v = validator(false);
        for (String t : ExportTestSupport.DEMO_TYPES) {
            assertEquals(List.of(), v.validate(t + ".schema.json", doc(t, "valid-1")), t);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void brokenDemoDocumentsFailAtTheExpectedPointer() throws IOException {
        MinimalSchemaValidator v = validator(false);
        Map<String, Object> expectations = CanonicalJson.asMap(CanonicalJson.parse(ExportTestSupport.resource(DOCS + "expectations.json")));
        assertEquals(ExportTestSupport.DEMO_TYPES.size() * 3, expectations.size());
        for (Map.Entry<String, Object> e : expectations.entrySet()) {
            String[] parts = e.getKey().split("/");
            List<String> violations = v.validate(parts[0] + ".schema.json", doc(parts[0], parts[1]));
            assertFalse(violations.isEmpty(), e.getKey() + " should fail");
            for (Object pointer : (List<Object>) e.getValue()) {
                assertTrue(violations.stream().anyMatch(x -> x.startsWith(pointer + ":")),
                        e.getKey() + " expected a violation at " + pointer + " but got " + violations);
            }
        }
    }

    @Test
    void bundleValidatesTheSameDocuments() throws IOException {
        MinimalSchemaValidator v = validator(true);
        for (String t : ExportTestSupport.DEMO_TYPES) {
            assertEquals(List.of(), v.validate(t, doc(t, "valid-1")), t);
            assertFalse(v.validate(t, doc(t, "invalid-nested")).isEmpty(), t);
        }
    }

    @Test
    void computedValuesStillValidateAsTheirType() throws IOException {
        MinimalSchemaValidator v = validator(false);
        @SuppressWarnings("unchecked")
        Map<String, Object> d = (Map<String, Object>) doc("demo_person", "valid-1");
        d.put("full_name", 5); // computed string field holding a number
        assertEquals(1, v.validate("demo_person.schema.json", d).size());
    }
}
