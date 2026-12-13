package com.hitorro.jsontypesystem.export;

import com.hitorro.jsontypesystem.export.DescriptorChange.Kind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Classifies the differences between two descriptors (rules in docs/type-export.md). The result is sorted by
 * path then severity. {@code sourceRevision}, {@code configHash} and {@code contentHash} are never reported.
 */
public final class DescriptorDiff {

    private static final Map<String, Set<String>> WIDENING = Map.of(
            "byte", Set.of("short", "int", "long"),
            "short", Set.of("int", "long"),
            "int", Set.of("long"),
            "float", Set.of("double"));

    private DescriptorDiff() {
    }

    /** Diffs two sets of descriptors keyed by type name: a new type is ADDITIVE, a removed one BREAKING. */
    public static List<DescriptorChange> compareAll(Map<String, TypeDescriptor> older, Map<String, TypeDescriptor> newer) {
        List<DescriptorChange> out = new ArrayList<>();
        for (String name : new TreeSet<>(union(older.keySet(), newer.keySet()))) {
            TypeDescriptor o = older.get(name);
            TypeDescriptor n = newer.get(name);
            if (o == null) {
                out.add(new DescriptorChange(Kind.ADDITIVE, name, "type added"));
            } else if (n == null) {
                out.add(new DescriptorChange(Kind.BREAKING, name, "type removed"));
            } else {
                out.addAll(compare(o, n));
            }
        }
        out.sort(null);
        return out;
    }

    public static List<DescriptorChange> compare(TypeDescriptor older, TypeDescriptor newer) {
        List<DescriptorChange> out = new ArrayList<>();
        String t = newer.name();
        if (!Objects.equals(older.superType(), newer.superType())) {
            out.add(new DescriptorChange(Kind.BREAKING, t + ".super", older.superType() + " -> " + newer.superType()));
        }
        if (!Objects.equals(older.primitive(), newer.primitive())) {
            Kind k = widens(older.primitive(), newer.primitive()) ? Kind.ADDITIVE : Kind.BREAKING;
            out.add(new DescriptorChange(k, t + ".primitive", older.primitive() + " -> " + newer.primitive()));
        }
        if (older.fetchLang() != newer.fetchLang()) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, t + ".fetchLang", older.fetchLang() + " -> " + newer.fetchLang()));
        }
        if (!Objects.equals(older.indexSeeker(), newer.indexSeeker())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, t + ".indexSeeker", older.indexSeeker() + " -> " + newer.indexSeeker()));
        }
        if (!Objects.equals(older.description(), newer.description())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, t + ".description", "description changed"));
        }

        for (FieldDescriptor of : older.fields()) {
            FieldDescriptor nf = newer.field(of.name());
            if (nf == null) {
                out.add(new DescriptorChange(Kind.BREAKING, t + "." + of.name(), "field removed"));
            } else {
                compareField(t + "." + of.name(), of, nf, out);
            }
        }
        for (FieldDescriptor nf : newer.fields()) {
            if (older.field(nf.name()) == null) {
                out.add(new DescriptorChange(Kind.ADDITIVE, t + "." + nf.name(), "field added"));
            }
        }

        for (String kind : new TreeSet<>(union(older.projections().keySet(), newer.projections().keySet()))) {
            Set<String> before = selected(older, kind);
            Set<String> after = selected(newer, kind);
            for (String f : new TreeSet<>(union(before, after))) {
                if (before.contains(f) != after.contains(f)) {
                    out.add(new DescriptorChange(Kind.PROJECTION_ONLY, t + "." + f + ".projections." + kind,
                            after.contains(f) ? "now emitted by '" + kind + "'" : "no longer emitted by '" + kind + "'"));
                }
            }
        }
        out.sort(null);
        return out;
    }

    private static void compareField(String path, FieldDescriptor o, FieldDescriptor n, List<DescriptorChange> out) {
        if (o.computed() != n.computed()) {
            out.add(new DescriptorChange(Kind.BREAKING, path + ".computed", o.computed() + " -> " + n.computed()));
        }
        if (o.vector() != n.vector()) {
            out.add(new DescriptorChange(Kind.BREAKING, path + ".vector", o.vector() + " -> " + n.vector()));
        }
        if (o.i18n() != n.i18n()) {
            out.add(new DescriptorChange(Kind.BREAKING, path + ".i18n", o.i18n() + " -> " + n.i18n()));
        }
        String ot = o.primitive() != null ? o.primitive() : o.type();
        String nt = n.primitive() != null ? n.primitive() : n.type();
        if (!ot.equals(nt)) {
            Kind k = widens(o.primitive(), n.primitive()) ? Kind.ADDITIVE : Kind.BREAKING;
            out.add(new DescriptorChange(k, path + ".type", o.type() + " -> " + n.type()));
        } else if (!o.type().equals(n.type())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, path + ".type", "type reference " + o.type() + " -> " + n.type()));
        }
        if (!o.derivedFrom().equals(n.derivedFrom())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, path + ".derivedFrom", o.derivedFrom() + " -> " + n.derivedFrom()));
        }
        if (!Objects.equals(o.mapper(), n.mapper())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, path + ".mapper", o.mapper() + " -> " + n.mapper()));
        }
        if (!o.groups().equals(n.groups())) {
            out.add(new DescriptorChange(Kind.PROJECTION_ONLY, path + ".groups", describe(o) + " -> " + describe(n)));
        }
    }

    private static String describe(FieldDescriptor f) {
        List<String> parts = new ArrayList<>();
        for (GroupDescriptor g : f.groups()) {
            parts.add(g.name() + "/" + g.method() + g.tags() + (g.isDefault() ? "*" : ""));
        }
        return parts.toString();
    }

    private static Set<String> selected(TypeDescriptor d, String kind) {
        ProjectionSelection s = d.projections().get(kind);
        return s == null ? Set.of() : s.fields().keySet();
    }

    private static boolean widens(String from, String to) {
        return from != null && to != null && WIDENING.getOrDefault(from, Set.of()).contains(to);
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> u = new TreeSet<>(a);
        u.addAll(b);
        return u;
    }

    /** The most severe kind in {@code changes}, or null when there are none. */
    public static Kind highest(List<DescriptorChange> changes) {
        Kind best = null;
        for (DescriptorChange c : changes) {
            if (best == null || c.kind().compareTo(best) > 0) {
                best = c.kind();
            }
        }
        return best;
    }

    /** Machine-readable form: {@code [{kind, path, detail}]}. */
    public static String toJson(List<DescriptorChange> changes) {
        List<Object> l = new ArrayList<>();
        for (DescriptorChange c : changes) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", c.kind().name());
            m.put("path", c.path());
            m.put("detail", c.detail());
            l.add(m);
        }
        return CanonicalJson.pretty(l);
    }
}
