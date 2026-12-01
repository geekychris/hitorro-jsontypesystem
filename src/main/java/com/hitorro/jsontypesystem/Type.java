/*
 * Copyright (c) 2006-2025 Chris Collins
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.hitorro.jsontypesystem;

import tools.jackson.databind.JsonNode;
import com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;
import com.hitorro.jsontypesystem.projections.plan.ProjectionKindRegistry;
import com.hitorro.util.core.classes.JsonNode2JsonInitable;
import com.hitorro.util.core.events.cache.HashCache;
import com.hitorro.util.core.iterator.mappers.BaseMapper;
import com.hitorro.util.core.map.MapUtil;
import com.hitorro.util.core.string.Fmt;
import com.hitorro.util.json.keys.*;
import com.hitorro.util.json.keys.propaccess.PAContext;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.typesystem.TypeBaseIntf;
import com.hitorro.util.typesystem.TypeFieldDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;


public class Type extends BaseT implements TypeBaseIntf {
    public static com.hitorro.util.json.keys.BooleanProperty fetchLangKey = new com.hitorro.util.json.keys.BooleanProperty("fetchlang", "", false);
    public static HashCache<String, HashCache<Type, ExecutionBuilder>> projectionCache = new HashCache<>(1000000
            , true, null, "execution builders", ExecutionBuilderCacheMapper.ebcm);
    public static com.hitorro.util.json.keys.StringProperty supertypeKey = new com.hitorro.util.json.keys.StringProperty("super", "object super type", null);
    public static JsonNode2JsonInitable<Field> fieldKey = new JsonNode2JsonInitable<>(Field.class, "class", Field.class);
    public static com.hitorro.util.json.keys.MapProperty<String, Field> fieldsKey =
            new com.hitorro.util.json.keys.MapProperty<>("fields", "", new HashMap<>(), nameKey, fieldKey);
    public static com.hitorro.util.json.keys.JsonInitableProperty<IndexSeeker> indexSeekerKey = new com.hitorro.util.json.keys.JsonInitableProperty<>("indexseeker", "", null, IndexSeeker.class, null);
    private static com.hitorro.util.json.keys.EnumProperty<com.hitorro.util.typesystem.TypeFieldDataType> primitiveTypeKey =
            new com.hitorro.util.json.keys.EnumProperty<>("primitivetype", "", null, TypeFieldDataType.fieldDataType);

    // HITORRO-4: projection kinds are not copied into ExecutionBuilderCacheMapper here any more.
    // ExecutionBuilderCacheMapper.apply looks each kind up in ProjectionKindRegistry when it is first
    // asked for, so a kind registered after this class has loaded (hitorro-index's "lucene" kind
    // registers from LuceneExecutionBuilderMapper's static block) still reaches
    // Type.projectionCache. A static block here would only see the kinds registered at that moment.

    private Type superType;
    private TypeFieldDataType primitiveType;
    private JsonNode node;
    private Map<String, Field> fields = new HashMap<>();
    /** Fields in JSON declaration order — see {@link #visitDeclarationOrder}. */
    private java.util.List<Field> declaredFieldOrder = new java.util.ArrayList<>();
    private boolean fetchLang;

    private IndexSeeker indexSeeker;

    /**
     * Identifies one shared plan cache: the caller's {@code name} plus the mapper's class and, for a
     * {@link BaseProjectionFactoryMapper}, its predicate's class. Two callers that pass the same name
     * with different mappers (say {@code JVSLuceneIndexWriter}'s {@code LuceneExecutionBuilderMapper}
     * and the registry-driven "lucene" mapper) get separate caches instead of whichever one asked
     * first silently serving plans built by the other.
     */
    private record ExecBuilderCacheKey(String name, Class<?> mapperClass, Class<?> predicateClass) {
        static ExecBuilderCacheKey of(String name, BaseMapper<Type, ExecutionBuilder> mapper) {
            Class<?> predicateClass = null;
            if (mapper instanceof BaseProjectionFactoryMapper<?> pfm && pfm.getPredicate() != null) {
                predicateClass = pfm.getPredicate().getClass();
            }
            return new ExecBuilderCacheKey(name, mapper.getClass(), predicateClass);
        }
    }

    /**
     * Plan caches shared across callers. Before HITORRO-4 {@link #getExecBuilderCache} built a new
     * {@link HashCache} on every call, so a caller that creates its mapper per request (as
     * {@code BaseProjectionMapper.setCache} in hitorro-objretrieval does) rebuilt its
     * {@link ExecutionBuilder} plan every time.
     *
     * <p>The key is {@link ExecBuilderCacheKey}: name, mapper class and predicate class. Predicate
     * <em>instances</em> are not part of the key, because callers like {@code BaseProjectionMapper}
     * build a new predicate object for the same tag selection on every call; such callers must put
     * the selection in {@code name} (it already does, e.g. {@code "JVS2SolrMapper:basic"}).</p>
     */
    private static final Map<ExecBuilderCacheKey, HashCache<Type, ExecutionBuilder>> sharedExecBuilderCaches =
            new ConcurrentHashMap<>();

    public static HashCache<Type, ExecutionBuilder> getExecBuilderCache(String name, BaseMapper<Type, ExecutionBuilder> mapper) {
        return sharedExecBuilderCaches.computeIfAbsent(ExecBuilderCacheKey.of(name, mapper),
                k -> new EngineAwareExecBuilderCache(name, mapper));
    }

    /**
     * A plan cache that keeps the plans built under each projection engine apart. A mapper picks
     * the engine when it builds a plan ({@code BaseProjectionFactoryMapper.usePlanEngine()}), so a
     * single cache would go on serving plans built under whichever engine was active first, and
     * changing {@code hitorro.projection.engine} while the JVM runs would have no effect on types
     * already projected. Callers hold on to the returned cache (e.g. {@code JVSLuceneIndexWriter}
     * keeps it in a static field), so the choice has to be made on every {@link #get}, not when the
     * cache is handed out.
     *
     * <p>The legacy plans live in this cache itself, exactly as before; the PLAN plans in a second
     * cache created the first time PLAN is asked for. A switch made while a plan is being built
     * can file that one plan under the other engine; switch between projections, not during one.</p>
     */
    static final class EngineAwareExecBuilderCache extends HashCache<Type, ExecutionBuilder> {
        private final String name;
        private final BaseMapper<Type, ExecutionBuilder> mapper;
        private volatile HashCache<Type, ExecutionBuilder> planPlans;

        EngineAwareExecBuilderCache(String name, BaseMapper<Type, ExecutionBuilder> mapper) {
            super(1000000, true, null, name, mapper);
            this.name = name;
            this.mapper = mapper;
        }

        @Override
        public ExecutionBuilder get(Type type) {
            if (ProjectionEngine.isPlanEngine()) {
                return planPlans().get(type);
            }
            return super.get(type);
        }

        private HashCache<Type, ExecutionBuilder> planPlans() {
            HashCache<Type, ExecutionBuilder> p = planPlans;
            if (p == null) {
                synchronized (this) {
                    p = planPlans;
                    if (p == null) {
                        p = new HashCache<>(1000000, true, null, name, mapper);
                        planPlans = p;
                    }
                }
            }
            return p;
        }

        @Override
        public void flushCacheBit() {
            super.flushCacheBit();
            HashCache<Type, ExecutionBuilder> p = planPlans;
            if (p != null) {
                p.flushCacheBit();
            }
        }
    }

    public String toString() {
        return Fmt.S("Type: %s", getName());
    }

    public Group getDefaultGroupFor(Propaccess access, String groupName) {
        Type t = this;
        Field f = null;
        for (int i = 0; i < access.length(); i++) {
            f = t.getField(access.get(i).name());
            if (f != null) {

                t = f.getType();
            } else {
                return null;
            }
        }
        if (f != null) {
            return f.getDefaultGroupFor(groupName);
        }
        return null;
    }

    public boolean isMultiValuedPath(Propaccess access) {
        Type t = this;
        for (int i = 0; i < access.length(); i++) {
            Field f = t.getField(access.get(i).name());
            if (f != null) {
                if (f.isVector()) {
                    return true;
                }
                t = f.getType();
            } else {
                return false;
            }
        }
        return false;
    }

    /**
     * Determine the common path length between path and fields of the type.
     *
     * @param access
     * @return
     */
    public int getMaxCommonDepth(Propaccess access) {
        Type t = this;
        for (int i = 0; i < access.length(); i++) {
            Field f = t.getField(access.get(i).name());
            if (f != null) {
                t = f.getType();
            } else {
                return i;
            }
        }
        return access.length();
    }

    public void visit(TypeVisitor visitor, Predicate<BaseT> filter, Propaccess path) {
        visitor.enterType(this, path);
        for (Field f : fields.values()) {
            path.append(f.getName());
            if (visitor.enterField(f, path)) {
                f.visit(visitor, filter, path);
            }
            visitor.leaveField(f, path);
            path.pop();
        }
        visitor.leaveType(this, path);
    }

    /**
     * Same traversal as {@link #visit}, but walks fields (and, via {@link Field#visitDeclarationOrder},
     * each field's groups) in the order they were declared in the type's JSON, via
     * {@link #declaredFieldOrder}, instead of {@code fields.values()}'s {@code HashMap} order.
     *
     * <p>HITORRO-4: gated behind {@code -Dhitorro.projection.engine=PLAN}
     * ({@link com.hitorro.jsontypesystem.projections.plan.ProjectionEngine#isPlanEngine()}) rather
     * than replacing {@link #visit} outright, because declaration order is a different order than
     * today's {@code HashMap} order — switching unconditionally would silently change the output of
     * order-sensitive projections (fingerprint's digest; see {@code FingerprintOrderingTest}).</p>
     */
    public void visitDeclarationOrder(TypeVisitor visitor, Predicate<BaseT> filter, Propaccess path) {
        visitor.enterType(this, path);
        for (Field f : declaredFieldOrder) {
            path.append(f.getName());
            if (visitor.enterField(f, path)) {
                f.visitDeclarationOrder(visitor, filter, path);
            }
            visitor.leaveField(f, path);
            path.pop();
        }
        visitor.leaveType(this, path);
    }

    /** Returns {@link #declaredFieldOrder} — fields in the order declared in this type's JSON
     *  (inherited fields from a supertype appear first, in the supertype's own declared order,
     *  matching {@link com.hitorro.util.core.map.MapUtil#mergeMaps}'s override semantics). */
    public java.util.List<Field> getDeclaredFieldOrder() {
        return declaredFieldOrder;
    }

    @Override
    public boolean init(final JsonNode node) {
        boolean flag = super.init(node);
        this.node = node;
        superType = JsonTypeSystem.getMe().getType(supertypeKey.apply(node));

        fields = fieldsKey.apply(node);
        if (superType != null) {
            fields = MapUtil.mergeMaps(superType.fields, fields);
        }
        declaredFieldOrder = computeDeclaredFieldOrder(node);

        primitiveType = primitiveTypeKey.apply(node);
        if (primitiveType == null && superType != null) {
            primitiveType = superType.primitiveType;
        }
        indexSeeker = indexSeekerKey.apply(node);
        if (indexSeeker == null && superType != null) {
            indexSeeker = superType.indexSeeker;
        }
        fetchLang = fetchLangKey.apply(node);

        return flag;
    }

    public boolean fetchLang() {
        return fetchLang;
    }

    public JsonNode getNode() {
        return node;
    }

    public IndexSeeker getIndexSeeker() {
        return indexSeeker;
    }

    public boolean isPrimitiveType() {
        return primitiveType != null;
    }

    public TypeFieldDataType getPrimitiveType() {
        return primitiveType;
    }

    public Type getSuper() {
        return superType;
    }

    public Field getField(String name) {
        Field f = fields.get(name.toLowerCase());
        if (f == null && superType != null) {
            return superType.getField(name);
        }
        return f;
    }

    public Field getField(Propaccess access) {
        return getField(access, 0, access.length() - 1);
    }

    public Field getField(Propaccess access, int maxDepth) {
        return getField(access, 0, Math.min(access.length() - 1, maxDepth));
    }

    private Field getField(Propaccess access, int depth, int maxDepth) {
        //XXX how do we model [][]?

        Field f = getField(access.get(depth).name());
        if (f != null && depth < maxDepth) {
            return f.getType().getField(access, depth + 1, maxDepth);
        }
        return f;
    }

    /**
     * Builds {@link #declaredFieldOrder}: supertype fields first (in the supertype's own declared
     * order), then this type's own {@code "fields"} JSON array in array order, skipping duplicates.
     * Anything in {@link #fields} that neither step reaches (shouldn't normally happen) is appended
     * last in {@code HashMap} order, so nothing is silently dropped from the walk.
     */
    private java.util.List<Field> computeDeclaredFieldOrder(final JsonNode initNode) {
        java.util.List<Field> order = new java.util.ArrayList<>();
        java.util.Set<Field> seen = new java.util.HashSet<>();
        if (superType != null) {
            for (Field f : superType.getDeclaredFieldOrder()) {
                Field resolved = fields.get(f.getName().toLowerCase());
                if (resolved != null && seen.add(resolved)) {
                    order.add(resolved);
                }
            }
        }
        JsonNode fieldsNode = initNode.get("fields");
        if (fieldsNode != null && fieldsNode.isArray()) {
            for (JsonNode fieldNode : fieldsNode) {
                JsonNode nameNode = fieldNode.get("name");
                if (nameNode == null) {
                    continue;
                }
                Field resolved = fields.get(nameNode.asString().toLowerCase());
                if (resolved != null && seen.add(resolved)) {
                    order.add(resolved);
                }
            }
        }
        for (Field f : fields.values()) {
            if (seen.add(f)) {
                order.add(f);
            }
        }
        return order;
    }

    public PAContext getPaContext() {
        //XXX replace with one that uses this type
        return new PAContextTyped(this);
    }
}


class ExecutionBuilderCacheMapper extends BaseMapper<String, HashCache<Type, ExecutionBuilder>> {
    public static ExecutionBuilderCacheMapper ebcm = new ExecutionBuilderCacheMapper();
    /** Mappers added explicitly with {@link #add}; they take precedence over the registry. */
    private final Map<String, BaseMapper<Type, ExecutionBuilder>> factories = new ConcurrentHashMap<>();

    public void add(String key, BaseMapper<Type, ExecutionBuilder> mapper) {
        factories.put(key, mapper);
    }

    @Override
    public HashCache<Type, ExecutionBuilder> apply(final String s) {
        BaseMapper<Type, ExecutionBuilder> mapper = factories.get(s);
        if (mapper == null && ProjectionKindRegistry.isRegistered(s)) {
            // Looked up when first asked for, not copied at class-load time, so a kind registered
            // later (e.g. by a downstream module's static block) is still found. projectionCache
            // does not cache a null result, so asking before the kind registers is harmless.
            mapper = ProjectionKindRegistry.mapperFor(s);
        }
        if (mapper == null) {
            return null;
        }

        return Type.getExecBuilderCache(s, mapper);
    }
}
