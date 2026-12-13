package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the round trip: the test validator must reject bad input or "documents validate" proves nothing. */
class MinimalSchemaValidatorTest {

    private static MinimalSchemaValidator with(String id, String schema) {
        return new MinimalSchemaValidator(Map.of(id, CanonicalJson.parse(schema),
                "inner.json", CanonicalJson.parse("{\"type\":\"integer\"}")));
    }

    private static List<String> run(String schema, String doc) {
        return with("s.json", schema).validate("s.json", CanonicalJson.parse(doc));
    }

    @Test
    void acceptsMatchingDocument() {
        assertEquals(List.of(), run("{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"string\"}},\"required\":[\"a\"]}", "{\"a\":\"x\"}"));
    }

    @Test
    void rejectsWrongType() {
        assertEquals(1, run("{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"string\"}}}", "{\"a\":1}").size());
    }

    @Test
    void rejectsMissingRequired() {
        assertTrue(run("{\"type\":\"object\",\"required\":[\"a\"]}", "{}").get(0).contains("missing required a"));
    }

    @Test
    void rejectsBadArrayItem() {
        List<String> v = run("{\"type\":\"array\",\"items\":{\"type\":\"integer\"}}", "[1,\"x\"]");
        assertEquals(1, v.size());
        assertTrue(v.get(0).startsWith("/1:"));
    }

    @Test
    void followsRefsAndRejectsUnresolvedOnes() {
        assertEquals(List.of(), run("{\"properties\":{\"a\":{\"$ref\":\"inner.json\"}}}", "{\"a\":3}"));
        assertEquals(1, run("{\"properties\":{\"a\":{\"$ref\":\"inner.json\"}}}", "{\"a\":\"no\"}").size());
        assertTrue(run("{\"properties\":{\"a\":{\"$ref\":\"missing.json\"}}}", "{\"a\":3}").get(0).contains("unresolved"));
    }

    @Test
    void allOfAndAdditionalProperties() {
        assertEquals(1, run("{\"allOf\":[{\"type\":\"object\",\"required\":[\"a\"]}]}", "{}").size());
        assertEquals(1, run("{\"properties\":{},\"additionalProperties\":false}", "{\"z\":1}").size());
    }
}
