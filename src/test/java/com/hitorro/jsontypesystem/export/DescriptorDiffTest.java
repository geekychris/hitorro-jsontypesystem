package com.hitorro.jsontypesystem.export;

import com.hitorro.jsontypesystem.export.DescriptorChange.Kind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Classification rules, run against mutations of the fixture descriptor {@code diff-fixtures/base.descriptor.json}. */
class DescriptorDiffTest {
    private static final String BASE = ExportTestSupport.resource("diff-fixtures/base.descriptor.json");

    private static TypeDescriptor base() {
        return TypeDescriptor.fromJson(BASE);
    }

    @SuppressWarnings("unchecked")
    private static TypeDescriptor mutated(Consumer<Map<String, Object>> change) {
        Map<String, Object> m = CanonicalJson.asMap(CanonicalJson.parse(BASE));
        change.accept(m);
        return TypeDescriptor.fromJson(CanonicalJson.pretty(m));
    }

    private static Map<String, Object> field(Map<String, Object> m, String name) {
        for (Object o : CanonicalJson.asList(m.get("fields"))) {
            if (name.equals(CanonicalJson.asMap(o).get("name"))) {
                return CanonicalJson.asMap(o);
            }
        }
        throw new AssertionError(name);
    }

    private static List<DescriptorChange> diff(Consumer<Map<String, Object>> change) {
        return DescriptorDiff.compare(base(), mutated(change));
    }

    private static void assertSingle(Kind kind, String path, List<DescriptorChange> changes) {
        assertEquals(1, changes.size(), changes::toString);
        assertEquals(kind, changes.get(0).kind(), changes::toString);
        assertEquals(path, changes.get(0).path());
    }

    @Test
    void identicalIsEmpty() {
        assertEquals(List.of(), DescriptorDiff.compare(base(), base()));
        assertEquals(null, DescriptorDiff.highest(List.of()));
    }

    @Test
    void revisionAndHashOnlyDifferenceIsEmpty() {
        assertEquals(List.of(), diff(m -> {
            m.put("sourceRevision", "rev-2");
            m.put("configHash", "sha256:ff");
            m.put("contentHash", "sha256:ee");
        }));
    }

    @Test
    void addedFieldIsAdditive() {
        List<DescriptorChange> c = diff(m -> {
            Map<String, Object> f = new LinkedHashMap<>(field(m, "title"));
            f.put("name", "subtitle");
            f.put("groups", List.of());
            CanonicalJson.asList(m.get("fields")).add(f);
        });
        assertSingle(Kind.ADDITIVE, "demo_thing.subtitle", c);
    }

    @Test
    void removedFieldIsBreaking() {
        List<DescriptorChange> c = DescriptorDiff.compare(base(), mutated(m -> CanonicalJson.asList(m.get("fields")).remove(field(m, "labels"))));
        assertSingle(Kind.BREAKING, "demo_thing.labels", c);
    }

    @Test
    void typeChangeIsBreaking() {
        assertSingle(Kind.BREAKING, "demo_thing.title.type", diff(m -> {
            field(m, "title").put("type", "core_boolean");
            field(m, "title").put("primitive", "boolean");
        }));
        assertSingle(Kind.BREAKING, "demo_thing.title.type", diff(m -> {
            field(m, "title").put("type", "core_mls");
            field(m, "title").remove("primitive");
        }));
    }

    @Test
    void numericWideningIsAdditiveAndNarrowingBreaking() {
        assertSingle(Kind.ADDITIVE, "demo_thing.count.type", diff(m -> {
            field(m, "count").put("type", "core_long");
            field(m, "count").put("primitive", "long");
        }));
        Map<String, Object> narrowed = CanonicalJson.asMap(CanonicalJson.parse(BASE));
        field(narrowed, "count").put("primitive", "long");
        TypeDescriptor wide = TypeDescriptor.fromJson(CanonicalJson.pretty(narrowed));
        assertSingle(Kind.BREAKING, "demo_thing.count.type", DescriptorDiff.compare(wide, base()));
    }

    @Test
    void sameShapeDifferentTypeReferenceIsProjectionOnly() {
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title.type", diff(m -> field(m, "title").put("type", "core_url")));
    }

    @Test
    void vectorFlipIsBreakingBothWays() {
        assertSingle(Kind.BREAKING, "demo_thing.labels.vector", diff(m -> field(m, "labels").put("vector", false)));
        assertSingle(Kind.BREAKING, "demo_thing.title.vector", diff(m -> field(m, "title").put("vector", true)));
    }

    @Test
    void storedToComputedIsBreaking() {
        assertSingle(Kind.BREAKING, "demo_thing.title.computed", diff(m -> field(m, "title").put("computed", true)));
        assertSingle(Kind.BREAKING, "demo_thing.title_clean.computed", diff(m -> field(m, "title_clean").put("computed", false)));
    }

    @Test
    void i18nFlipIsBreaking() {
        assertSingle(Kind.BREAKING, "demo_thing.title.i18n", diff(m -> field(m, "title").put("i18n", true)));
    }

    @Test
    void indexTagChangeIsProjectionOnly() {
        List<DescriptorChange> c = diff(m -> {
            Map<String, Object> g = CanonicalJson.asMap(CanonicalJson.asList(field(m, "title").get("groups")).get(0));
            g.put("tags", List.of("advanced"));
        });
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title.groups", c);
    }

    @Test
    void groupMethodChangeIsProjectionOnly() {
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title.groups", diff(m ->
                CanonicalJson.asMap(CanonicalJson.asList(field(m, "title").get("groups")).get(0)).put("method", "identifier")));
    }

    @Test
    void derivedInputAndMapperChangesAreProjectionOnly() {
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title_clean.derivedFrom",
                diff(m -> field(m, "title_clean").put("derivedFrom", List.of("title", "labels"))));
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title_clean.mapper",
                diff(m -> field(m, "title_clean").put("mapper", "dynamic-mapper:other")));
    }

    @Test
    void kindMembershipChangeIsProjectionOnly() {
        List<DescriptorChange> c = diff(m -> CanonicalJson.asMap(m.get("projections")).remove("index"));
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.title.projections.index", c);
        assertTrue(c.get(0).detail().contains("no longer emitted"));
    }

    @Test
    void typeLevelChanges() {
        assertSingle(Kind.BREAKING, "demo_thing.super", diff(m -> m.put("super", "core_other")));
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.fetchLang", diff(m -> m.put("fetchLang", true)));
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.indexSeeker", diff(m -> m.put("indexSeeker", "iso-language-seeker")));
        assertSingle(Kind.PROJECTION_ONLY, "demo_thing.description", diff(m -> m.put("description", "new text")));
    }

    @Test
    void mixedChangesReportWorstAndSortedByPath() {
        List<DescriptorChange> c = diff(m -> {
            field(m, "labels").put("vector", false);                       // BREAKING
            field(m, "title_clean").put("derivedFrom", List.of("labels")); // PROJECTION_ONLY
            Map<String, Object> f = new LinkedHashMap<>(field(m, "count"));
            f.put("name", "added");
            CanonicalJson.asList(m.get("fields")).add(f);                  // ADDITIVE
        });
        assertEquals(Kind.BREAKING, DescriptorDiff.highest(c));
        List<String> paths = new ArrayList<>();
        c.forEach(x -> paths.add(x.path()));
        assertEquals(List.of("demo_thing.added", "demo_thing.labels.vector", "demo_thing.title_clean.derivedFrom"), paths);
        assertEquals(Kind.ADDITIVE, DescriptorDiff.highest(c.subList(0, 1)));
    }

    @Test
    void addedAndRemovedTypes() {
        Map<String, TypeDescriptor> none = Map.of();
        Map<String, TypeDescriptor> one = Map.of("demo_thing", base());
        assertSingle(Kind.ADDITIVE, "demo_thing", DescriptorDiff.compareAll(none, one));
        assertSingle(Kind.BREAKING, "demo_thing", DescriptorDiff.compareAll(one, none));
    }
}
