package com.hitorro.jsontypesystem.export;

import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.JsonTypeSystem;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.TypeVisitor;
import com.hitorro.jsontypesystem.projections.plan.ProjectionKindRegistry;
import com.hitorro.util.core.EnvCore;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Builds a {@link TypeDescriptor} for a type loaded through {@link JsonTypeSystem}. Fields come from
 * {@link Type#visitDeclarationOrder} (declaration order, supertype first) with a recording
 * {@link TypeVisitor}. Per-kind selection applies each registered kind's own group predicate
 * ({@link ProjectionKindRegistry.Registration#predicateSupplier()}) to the field's groups, which is the
 * filter the projection engine uses, so the descriptor cannot drift from engine behaviour.
 */
public final class TypeDescriptorBuilder {

    private TypeDescriptorBuilder() {
    }

    /** Config file stem for a type reference: names without an underscore live under {@code core_}. */
    public static String canonicalName(String ref) {
        String k = ref.toLowerCase(Locale.ROOT);
        return k.contains("_") ? k : "core_" + k;
    }

    /** Type names found in {@code $HT_BIN/config/types}, sorted. */
    public static List<String> discoverTypeNames() {
        File dir = new File(EnvCore.getBin(), "config/types");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        List<String> names = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                names.add(f.getName().substring(0, f.getName().length() - ".json".length()));
            }
        }
        names.sort(null);
        return names;
    }

    public static TypeDescriptor build(String typeName, ExportOptions opts) {
        String name = canonicalName(typeName);
        Type type = JsonTypeSystem.getMe().getType(name);
        if (type == null) {
            throw new IllegalArgumentException("unknown type '" + typeName + "'");
        }
        RecordingVisitor rv = new RecordingVisitor();
        type.visitDeclarationOrder(rv, g -> true, new Propaccess(""));
        List<FieldDescriptor> fields = new ArrayList<>();
        for (Field f : rv.fields) {
            fields.add(describe(f));
        }

        Map<String, ProjectionSelection> projections = new LinkedHashMap<>();
        for (String kind : kinds(opts)) {
            ProjectionKindRegistry.Registration reg = ProjectionKindRegistry.get(kind);
            if (reg == null) {
                throw new IllegalArgumentException("projection kind '" + kind + "' is not registered");
            }
            Predicate<BaseT> pred = reg.predicateSupplier().get();
            Map<String, List<GroupDescriptor>> sel = new LinkedHashMap<>();
            for (Field f : rv.fields) {
                List<GroupDescriptor> accepted = new ArrayList<>();
                for (Group g : groupsOf(f)) {
                    if (pred.test(g)) {
                        accepted.add(describe(g));
                    }
                }
                if (!accepted.isEmpty()) {
                    sel.put(f.getName(), accepted);
                }
            }
            projections.put(kind, new ProjectionSelection(kind, sel));
        }

        JsonNode node = type.getNode();
        String sup = type.getSuper() == null ? null : superName(node);
        String description = node.hasNonNull("description") ? node.get("description").asString() : null;
        String seeker = null;
        for (Type c = type; c != null && seeker == null; c = c.getSuper()) {
            seeker = textOf(c.getNode().get("indexseeker"), "class");
        }
        String rev = opts.sourceRevision() == null ? ExportOptions.UNSPECIFIED : opts.sourceRevision();
        TypeDescriptor d = new TypeDescriptor(TypeDescriptor.VERSION, name, description, sup, primitiveOf(type),
                type.fetchLang(), seeker, fields, projections, configHash(type), null, rev);
        return new TypeDescriptor(d.descriptorVersion(), d.name(), d.description(), d.superType(), d.primitive(),
                d.fetchLang(), d.indexSeeker(), d.fields(), d.projections(), d.configHash(),
                CanonicalJson.sha256(CanonicalJson.compactSorted(d.hashedMap())), rev);
    }

    private static java.util.Collection<String> kinds(ExportOptions opts) {
        return new TreeSet<>(opts.projectionKinds() != null ? opts.projectionKinds()
                : ProjectionKindRegistry.registeredNames());
    }

    private static String superName(JsonNode node) {
        JsonNode s = node.get("super");
        return s == null || s.isNull() || s.asString().isEmpty() ? null : canonicalName(s.asString());
    }

    private static String textOf(JsonNode n, String key) {
        return n != null && n.hasNonNull(key) ? n.get(key).asString() : null;
    }

    /** Primitive name of a type: its own or an inherited {@code primitivetype}, else null (composite). */
    static String primitiveOf(Type t) {
        for (Type c = t; c != null; c = c.getSuper()) {
            String p = textOf(c.getNode(), "primitivetype");
            if (p != null && !p.isEmpty()) {
                return p.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static FieldDescriptor describe(Field f) {
        JsonNode n = f.getMetaNode();
        String ref = canonicalName(textOf(n, "type") == null ? "" : textOf(n, "type"));
        Type target = f.getType();
        boolean computed = n.hasNonNull("dynamic");
        List<String> from = new ArrayList<>();
        String mapper = null;
        if (computed) {
            JsonNode dyn = n.get("dynamic");
            if (dyn.has("fields")) {
                for (JsonNode in : dyn.get("fields")) {
                    String s = in.asString();
                    from.add(s.startsWith(".") ? s.substring(1) : s);
                }
            }
            String cls = textOf(dyn, "class");
            String inner = textOf(dyn.get("mapper"), "class");
            mapper = inner != null && !inner.isEmpty() ? cls + ":" + inner : cls;
        }
        List<GroupDescriptor> groups = new ArrayList<>();
        for (Group g : groupsOf(f)) {
            groups.add(describe(g));
        }
        return new FieldDescriptor(f.getName(), ref, target == null ? null : primitiveOf(target), f.isVector(),
                f.isI18n(), computed, from, mapper, groups);
    }

    private static List<Group> groupsOf(Field f) {
        List<Group> out = new ArrayList<>();
        JsonNode gs = f.getMetaNode().get("groups");
        if (gs != null && gs.isArray()) {
            for (JsonNode gn : gs) {
                Group g = new Group();
                g.init(gn);
                out.add(g);
            }
        }
        return out;
    }

    private static GroupDescriptor describe(Group g) {
        return new GroupDescriptor(g.getName(), g.getMethod(), new ArrayList<>(g.getTags()), g.isDefault());
    }

    /** sha256 over the raw config of the type and its supertype chain, keys sorted. */
    private static String configHash(Type t) {
        List<Object> chain = new ArrayList<>();
        for (Type c = t; c != null; c = c.getSuper()) {
            chain.add(CanonicalJson.parse(c.getNode().toString()));
        }
        return CanonicalJson.sha256(CanonicalJson.compactSorted(chain));
    }

    /** Records top-level fields in visit order; does not descend into field types. */
    private static final class RecordingVisitor implements TypeVisitor<RecordingVisitor> {
        final List<Field> fields = new ArrayList<>();

        @Override public void enterType(Type type, Propaccess path) { }
        @Override public void leaveType(Type type, Propaccess path) { }
        @Override public boolean enterField(Field field, Propaccess path) {
            fields.add(field);
            return false;
        }
        @Override public void leaveField(Field field, Propaccess path) { }
        @Override public void enterGroup(Field field, Group group, Propaccess path) { }
        @Override public void leaveGroup(Field field, Group group, Propaccess path) { }
    }
}
