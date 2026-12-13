package com.hitorro.jsontypesystem.export;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypeDescriptorBuilderTest {

    private static TypeDescriptor build(String type) {
        return TypeDescriptorBuilder.build(type, ExportTestSupport.opts());
    }

    @Test
    void primitiveType() {
        TypeDescriptor d = build("core_string");
        assertEquals(1, d.descriptorVersion());
        assertEquals("string", d.primitive());
        assertTrue(d.fields().isEmpty());
    }

    @Test
    void canonicalNameAddsCorePrefixOnlyWhenNoUnderscore() {
        assertEquals("core_string", TypeDescriptorBuilder.canonicalName("String"));
        assertEquals("demo_ticket", TypeDescriptorBuilder.canonicalName("demo_ticket"));
    }

    @Test
    void supertypeFieldsComeFirstInDeclarationOrder() {
        TypeDescriptor d = build("demo_ticket");
        assertEquals("core_sysobject", d.superType());
        List<String> names = d.fields().stream().map(FieldDescriptor::name).collect(Collectors.toList());
        assertEquals(List.of("id", "times", "title", "body", "description", "ticket_number"), names.subList(0, 6));
        assertEquals("attachments", names.get(names.size() - 1));
    }

    @Test
    void arraysAndPrimitivesOnFields() {
        TypeDescriptor d = build("demo_ticket");
        FieldDescriptor tags = d.field("tags");
        assertTrue(tags.vector());
        assertEquals("string", tags.primitive());
        assertEquals("core_string", tags.type());
        FieldDescriptor issue = d.field("issue");
        assertEquals("core_mls", issue.type());
        assertNull(issue.primitive());
        assertEquals("date", d.field("due_date").primitive());
    }

    @Test
    void computedFieldsRecordNormalisedInputs() {
        TypeDescriptor d = build("core_mlselem");
        FieldDescriptor seg = d.field("segmented");
        assertTrue(seg.computed());
        assertEquals(List.of("segmented_span", "clean"), seg.derivedFrom());
        assertEquals("sentence-segmenter", seg.mapper());
        assertEquals("dynamic-mapper:html-scrubber", d.field("clean").mapper());
        assertFalse(d.field("text").computed());
        assertTrue(d.field("text").i18n());
        assertTrue(d.fetchLang());
        assertEquals("iso-language-seeker", d.indexSeeker());
    }

    @Test
    void disabledDynamicBlockIsNotComputed() {
        assertFalse(build("core_mlselem").field("dependency").computed());
    }

    @Test
    void groupsKeepDeclarationOrderAndTags() {
        FieldDescriptor f = build("core_mlselem").field("segmented_answers");
        assertEquals(2, f.groups().size());
        assertEquals(List.of(), f.groups().get(0).tags());
        assertEquals(List.of("answers"), f.groups().get(1).tags());
    }

    @Test
    void perKindSelectionUsesTheKindPredicate() {
        TypeDescriptor d = build("core_mlselem");
        ProjectionSelection index = d.projections().get("index");
        assertNotNull(index);
        assertTrue(index.fields().containsKey("clean"));
        assertTrue(index.fields().containsKey("segmented"));
        assertFalse(index.fields().containsKey("pos"));
        assertTrue(d.projections().get("enrich").fields().containsKey("pos"));
        assertEquals(ExportTestSupport.KINDS, d.projections().keySet());
        assertTrue(d.projections().get("redact").fields().isEmpty());
    }

    @Test
    void hashesAndRevision() {
        TypeDescriptor a = build("demo_ticket");
        TypeDescriptor b = TypeDescriptorBuilder.build("demo_ticket", ExportTestSupport.opts().withRevision("abc123"));
        assertEquals("unspecified", a.sourceRevision());
        assertEquals("abc123", b.sourceRevision());
        assertEquals(a.contentHash(), b.contentHash());
        assertEquals(a.configHash(), b.configHash());
        assertTrue(a.contentHash().startsWith("sha256:"));
        assertFalse(a.contentHash().equals(build("demo_article").contentHash()));
    }

    @Test
    void jsonRoundTrips() {
        TypeDescriptor d = build("core_mlselem");
        assertEquals(d.toJson(), TypeDescriptor.fromJson(d.toJson()).toJson());
    }

    @Test
    void unknownTypeIsRejected() {
        ExportOptions o = ExportTestSupport.opts();
        assertThrows(IllegalArgumentException.class, () -> TypeDescriptorBuilder.build("no_such_type", o));
    }

    @Test
    void unsupportedDescriptorVersionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> TypeDescriptor.fromJson("{\"descriptorVersion\":2}"));
    }
}
