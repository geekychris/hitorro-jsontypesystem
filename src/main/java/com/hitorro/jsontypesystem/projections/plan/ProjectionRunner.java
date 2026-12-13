/*
 * Copyright (c) 2006-2026 Chris Collins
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
package com.hitorro.jsontypesystem.projections.plan;

import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * The explicit entry point of the PLAN engine: {@code run} one kind or {@code runFused} several in
 * one walk over a type. It does not look at {@code hitorro.projection.engine}; callers that keep a
 * legacy signature decide on the flag and call this. Plans are compiled with
 * {@code Type.visitDeclarationOrder} (or {@code visit} for a {@link WalkOrder#LEGACY} kind) into the
 * runner's own cache, keyed by kinds, tag selection and type, so they never mix with
 * {@code Type.getExecBuilderCache} entries.
 *
 * <p>Without {@code PlanOutputs.editSource(..)} the run reads a private snapshot of the source and
 * the caller's document is left byte-identical. Fused kinds share the walk's {@link ValueCache}
 * and run at each node in request order; a fused request takes one tag selection for all kinds.</p>
 */
public final class ProjectionRunner {

    private record PlanKey(List<PlanKind> kinds, String tags, WalkOrder order) {
    }

    /** Keyed by the kind instances (a record: its components, lambdas by identity), so a redefined kind never reuses a stale plan. */
    private static final Map<PlanKey, Map<Type, ExecutionBuilder>> PLANS = new ConcurrentHashMap<>();

    private ProjectionRunner() {
    }

    /** One kind, by registered name, with the kind's default tag selection. */
    public static ProjectionResult run(String kind, JVS source, PlanOutputs outputs) {
        return run(kind, source, outputs, null);
    }

    public static ProjectionResult run(String kind, JVS source, PlanOutputs outputs, TagSelection tags) {
        return runFused(List.of(kind), source, outputs, tags);
    }

    /** As {@link #run(String, JVS, PlanOutputs, TagSelection)} for a document whose type is not set on the JVS. */
    public static ProjectionResult run(String kind, Type type, JVS source, PlanOutputs outputs, TagSelection tags) {
        return runFused(List.of(kind), type, source, outputs, tags);
    }

    public static ProjectionResult runFused(List<String> kinds, Type type, JVS source, PlanOutputs outputs,
                                            TagSelection tags) {
        List<PlanKind> resolved = new ArrayList<>();
        for (String k : kinds) {
            resolved.add(ProjectionKindRegistry.requirePlanKind(k));
        }
        return runKinds(resolved, type, source, outputs, tags);
    }

    /** Several kinds, by registered name, in one walk. {@code tags} null: the kinds must agree on their default. */
    public static ProjectionResult runFused(List<String> kinds, JVS source, PlanOutputs outputs, TagSelection tags) {
        List<PlanKind> resolved = new ArrayList<>();
        for (String k : kinds) {
            resolved.add(ProjectionKindRegistry.requirePlanKind(k));
        }
        return runKinds(resolved, source, outputs, tags);
    }

    /** Several kinds (registered or not) in one walk. */
    public static ProjectionResult runKinds(List<PlanKind> kinds, JVS source, PlanOutputs outputs, TagSelection tags) {
        Type type = source.getType();
        if (type == null) {
            throw new IllegalArgumentException("source has no type; set one before projecting");
        }
        return runKinds(kinds, type, source, outputs, tags);
    }

    public static ProjectionResult runKinds(List<PlanKind> kinds, Type type, JVS source, PlanOutputs outputs,
                                            TagSelection tags) {
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("no kinds requested");
        }
        TagSelection selection = selection(kinds, tags);
        for (PlanKind k : kinds) {
            var missing = outputs.missing(k.requires());
            if (!missing.isEmpty()) {
                throw new IllegalArgumentException("projection '" + k.name() + "' needs outputs " + missing);
            }
        }
        ExecutionBuilder plan = planFor(kinds, type, selection);
        ProjectionResult result = outputs.result();
        kinds.forEach(k -> result.kind(k.name()));
        PlanProjectionContext ctx = new PlanProjectionContext(source, outputs);

        RuntimeException pending = null;
        try {
            plan.getExecutor().project(ctx);
        } catch (ProjectionFailedException e) {
            pending = e;
        } catch (PropaccessError e) {
            pending = structural(kinds, result, e);
        } catch (RuntimeException e) {
            result.fail("walk", "", String.valueOf(e));
            pending = e;
        }
        boolean walkFailed = pending != null;
        for (PlanKind k : kinds) {
            if (k.finisher() != null) {
                try {
                    k.finisher().accept(ctx, walkFailed);
                } catch (RuntimeException e) {
                    if (pending == null) {
                        pending = e;
                    } else {
                        pending.addSuppressed(e);
                    }
                }
            }
        }
        if (pending != null) {
            throw pending;
        }
        return result;
    }

    private static RuntimeException structural(List<PlanKind> kinds, ProjectionResult result, PropaccessError e) {
        boolean strict = kinds.stream().anyMatch(k -> k.errorPolicy() != ErrorPolicy.SKIP);
        if (strict) {
            result.fail("walk", "", e.getMessage());
            return new ProjectionFailedException("document could not be walked: " + e.getMessage(), e, result);
        }
        result.skip("walk", "", e.getMessage());
        return null;
    }

    private static TagSelection selection(List<PlanKind> kinds, TagSelection tags) {
        if (tags != null) {
            return tags;
        }
        TagSelection first = kinds.get(0).defaultTags();
        for (PlanKind k : kinds) {
            if (!k.defaultTags().cacheKeySuffix().equals(first.cacheKeySuffix())) {
                throw new IllegalArgumentException("kinds " + kinds.stream().map(PlanKind::name).toList()
                        + " have different default tag selections; pass one explicitly");
            }
        }
        return first;
    }

    /** The compiled, cached plan for these kinds, selection and type. */
    public static ExecutionBuilder planFor(List<PlanKind> kinds, Type type, TagSelection tags) {
        WalkOrder order = kinds.get(0).walkOrder();
        for (PlanKind k : kinds) {
            if (k.walkOrder() != order) {
                throw new IllegalArgumentException("kinds with different walk orders cannot share a walk: "
                        + kinds.stream().map(PlanKind::name).toList());
            }
        }
        Map<Type, ExecutionBuilder> perType = PLANS.computeIfAbsent(
                new PlanKey(List.copyOf(kinds), tags.cacheKeySuffix(), order),
                k -> Collections.synchronizedMap(new WeakHashMap<>()));
        synchronized (perType) {
            ExecutionBuilder plan = perType.get(type);
            if (plan == null) {
                plan = compile(kinds, type, tags, order);
                perType.put(type, plan);
            }
            return plan;
        }
    }

    @SuppressWarnings("unchecked")
    private static ExecutionBuilder compile(List<PlanKind> kinds, Type type, TagSelection tags, WalkOrder order) {
        Predicate<BaseT> selected = b -> {
            if (!(b instanceof Group)) {
                return false;
            }
            for (PlanKind k : kinds) {
                if (k.groupSelector().test(b)) {
                    return true;
                }
            }
            return false;
        };
        Predicate<BaseT> filter = selected.and(tags.predicate());
        ExecutionBuilder builder = new ExecutionBuilder(new PlanExecutorFactory(kinds));
        Propaccess path = new Propaccess("");
        if (order == WalkOrder.DECLARATION) {
            type.visitDeclarationOrder(builder, filter, path);
        } else {
            type.visit(builder, filter, path);
        }
        builder.finalizeNode();
        return builder;
    }

    /** Number of distinct plan caches (kinds + selection + order); for tests. */
    public static int planCacheCount() {
        return PLANS.size();
    }
}
