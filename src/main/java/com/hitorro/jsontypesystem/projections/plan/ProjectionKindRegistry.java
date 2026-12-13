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
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper;
import com.hitorro.jsontypesystem.executors.EnrichFactory;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.ExecutorFactory;
import com.hitorro.jsontypesystem.executors.FingerprintFactory;
import com.hitorro.jsontypesystem.executors.I18nFactory;
import com.hitorro.jsontypesystem.executors.IndexerFactory;
import com.hitorro.jsontypesystem.executors.MaterializeFactory;
import com.hitorro.jsontypesystem.executors.RedactFactory;
import com.hitorro.jsontypesystem.executors.ValidateFactory;
import com.hitorro.jsontypesystem.executors.VectorizeFactory;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.projections.plan.actions.EnrichPlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.FingerprintPlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.I18nPlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.IndexPlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.MaterializePlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.RedactPlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.RemovePlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.ValidatePlanAction;
import com.hitorro.jsontypesystem.projections.plan.actions.VectorizePlanAction;
import com.hitorro.util.core.iterator.mappers.BaseMapper;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * HITORRO-4: the single place a projection kind registers itself. {@code Type.projectionCache}
 * resolves a kind name through this registry when the name is first asked for (see
 * {@code ExecutionBuilderCacheMapper.apply} in {@code Type.java}), so a new kind (in this module or,
 * as hitorro-index's {@code LuceneExecutionBuilderMapper} does for "lucene", in a downstream one) is
 * added with a single {@link #register} call and no edit to {@code Type.java}, whenever that call
 * happens relative to {@code Type}'s class loading.
 *
 * <p>All nine of today's jsontypesystem-level kinds are pre-registered below, reusing their
 * existing {@code ExecutorFactory}/{@code ExecutorAction} classes unchanged — this registry only
 * changes how a plan gets built and cached (via {@link BaseProjectionFactoryMapper#apply},
 * which picks declaration-order-vs-legacy, and the shared {@link Type#getExecBuilderCache}), not what each
 * action does. Only "index" has opted into the PLAN engine so far (the {@code planFactorySupplier}
 * below); the rest keep running their legacy factory under both engine settings until their own
 * differential proof lands.</p>
 */
public final class ProjectionKindRegistry {

    public record Registration(String name, Supplier<Predicate<BaseT>> predicateSupplier,
                                Supplier<ExecutorFactory> factorySupplier, ErrorPolicy errorPolicy,
                                Supplier<ExecutorFactory> planFactorySupplier) {
    }

    private static final Map<String, Registration> REGISTRATIONS = new ConcurrentHashMap<>();
    private static final Map<String, PlanKind> PLAN_KINDS = new ConcurrentHashMap<>();

    private ProjectionKindRegistry() {
    }

    /** Registers a kind that has not been ported to the PLAN engine yet. */
    public static void register(String name, Supplier<Predicate<BaseT>> predicateSupplier,
                                  Supplier<ExecutorFactory> factorySupplier, ErrorPolicy errorPolicy) {
        register(name, predicateSupplier, factorySupplier, errorPolicy, null);
    }

    /**
     * Registers a kind, optionally with a separate {@code planFactorySupplier} used instead of
     * {@code factorySupplier} when {@code -Dhitorro.projection.engine=PLAN} is set — mirrors
     * {@link BaseProjectionFactoryMapper#supportsPlanEngine()}'s per-kind opt-in so flipping the
     * flag never silently reorders a kind that hasn't been differentially proven.
     */
    public static void register(String name, Supplier<Predicate<BaseT>> predicateSupplier,
                                  Supplier<ExecutorFactory> factorySupplier, ErrorPolicy errorPolicy,
                                  Supplier<ExecutorFactory> planFactorySupplier) {
        REGISTRATIONS.put(name, new Registration(name, predicateSupplier, factorySupplier, errorPolicy, planFactorySupplier));
    }

    /**
     * HITORRO-72: registers a kind on the PLAN engine, once, by name: group selector, action factory,
     * error policy, walk order, default tags and required outputs. No per-kind factory or mapper
     * class is needed; {@link ProjectionRunner} compiles it through the one {@link PlanExecutorFactory}.
     */
    public static void registerPlan(PlanKind kind) {
        PLAN_KINDS.put(kind.name(), kind);
    }

    public static PlanKind planKind(String name) {
        return PLAN_KINDS.get(name);
    }

    public static Set<String> planKindNames() {
        return Collections.unmodifiableSet(PLAN_KINDS.keySet());
    }

    static PlanKind requirePlanKind(String name) {
        PlanKind k = PLAN_KINDS.get(name);
        if (k == null) {
            throw new IllegalArgumentException("No PLAN kind registered under '" + name + "'. Registered: "
                    + PLAN_KINDS.keySet());
        }
        return k;
    }

    public static Registration get(String name) {
        return REGISTRATIONS.get(name);
    }

    public static boolean isRegistered(String name) {
        return REGISTRATIONS.containsKey(name);
    }

    /** Every kind name currently registered. */
    public static Set<String> registeredNames() {
        return Collections.unmodifiableSet(REGISTRATIONS.keySet());
    }

    private static Registration requireRegistration(String kindName) {
        Registration reg = REGISTRATIONS.get(kindName);
        if (reg == null) {
            throw new IllegalArgumentException(
                    "No projection kind registered under '" + kindName + "'. Registered kinds: "
                            + REGISTRATIONS.keySet());
        }
        return reg;
    }

    /**
     * The mapper {@code Type.projectionCache} uses for a registered kind. Every call returns a new
     * instance of the same class with the same predicate, so it and {@link #compile} share one
     * {@link Type#getExecBuilderCache} entry for {@code name}.
     */
    public static BaseMapper<Type, ExecutionBuilder> mapperFor(String kindName) {
        return new RegistryDrivenMapper(requireRegistration(kindName));
    }

    /**
     * Builds (or fetches, if already built for this {@link Type}) the plan for a registered kind,
     * via the same {@link Type#getExecBuilderCache} entry that
     * {@code Type.projectionCache.get(kindName)} resolves to.
     */
    public static ExecutionBuilder compile(String kindName, Type type) {
        return Type.getExecBuilderCache(kindName, mapperFor(kindName)).get(type);
    }

    private static final class RegistryDrivenMapper extends BaseProjectionFactoryMapper {
        private final Registration reg;

        RegistryDrivenMapper(Registration reg) {
            this.reg = reg;
            predicate = reg.predicateSupplier().get();
            setCacheKey(reg.name());
        }

        @Override
        protected boolean supportsPlanEngine() {
            return reg.planFactorySupplier() != null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public ExecutionBuilder getFactory() {
            ExecutorFactory factory = usePlanEngine() ? reg.planFactorySupplier().get() : reg.factorySupplier().get();
            return new ExecutionBuilder(factory);
        }
    }

    static {
        register("index", () -> (Predicate<BaseT>) GroupNameFilter.indexFilter, IndexerFactory::new, ErrorPolicy.FAIL,
                PlanIndexerFactory::new);
        register("enrich", () -> (Predicate<BaseT>) GroupNameFilter.enrichFilter, EnrichFactory::new, ErrorPolicy.SKIP);
        // Matches RemoveExecutionBuilderMapper's own (separately tracked, pre-existing) predicate
        // choice — see its constructor comment — not touched by this ticket's registry addition.
        register("remove", () -> (Predicate<BaseT>) GroupNameFilter.enrichFilter, com.hitorro.jsontypesystem.executors.RemoveFactory::new, ErrorPolicy.SKIP);
        register("redact", () -> (Predicate<BaseT>) GroupNameFilter.redactFilter, RedactFactory::new, ErrorPolicy.FAIL_CLOSED);
        register("validate", () -> (Predicate<BaseT>) GroupNameFilter.validateFilter, ValidateFactory::new, ErrorPolicy.SKIP);
        // HITORRO-72: FAIL, not SKIP. A digest with a field silently missing can collide with another document's.
        register("fingerprint", () -> (Predicate<BaseT>) GroupNameFilter.fingerprintFilter, FingerprintFactory::new, ErrorPolicy.FAIL);
        register("materialize", () -> (Predicate<BaseT>) GroupNameFilter.materializeFilter, MaterializeFactory::new, ErrorPolicy.SKIP);
        register("i18n", () -> (Predicate<BaseT>) GroupNameFilter.i18nFilter, I18nFactory::new, ErrorPolicy.SKIP);
        register("vectorize", () -> (Predicate<BaseT>) GroupNameFilter.vectorizeFilter, VectorizeFactory::new, ErrorPolicy.SKIP);
    }

    // HITORRO-72: every kind on the PLAN engine. Walk order is DECLARATION everywhere; fingerprint's
    // legacy order is a HashMap function of the field-name set (FingerprintOrderProofTest), so
    // declaration order is a deliberate, reported difference. Switching it to WalkOrder.LEGACY is
    // a one-word change here. Remove keeps legacy's (odd) selector of groups named "enrich".
    private static final java.util.Set<PlanKind.Output> NONE = java.util.Set.of();

    @SuppressWarnings("unchecked")
    private static Predicate<BaseT> sel(Predicate<?> p) {
        return (Predicate<BaseT>) p;
    }

    static {
        registerPlan(new PlanKind("index", sel(GroupNameFilter.indexFilter), IndexPlanAction::create,
                ErrorPolicy.FAIL, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.TARGET)));
        registerPlan(new PlanKind("enrich", sel(GroupNameFilter.enrichFilter), EnrichPlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, NONE));
        registerPlan(new PlanKind("remove", sel(GroupNameFilter.enrichFilter), RemovePlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.EDITOR)));
        registerPlan(new PlanKind("redact", sel(GroupNameFilter.redactFilter), RedactPlanAction::create,
                ErrorPolicy.FAIL_CLOSED, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.EDITOR),
                RedactPlanAction::finish));
        registerPlan(new PlanKind("validate", sel(GroupNameFilter.validateFilter), ValidatePlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.VIOLATIONS)));
        registerPlan(new PlanKind("fingerprint", sel(GroupNameFilter.fingerprintFilter), FingerprintPlanAction::create,
                ErrorPolicy.FAIL, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.FINGERPRINT)));
        registerPlan(new PlanKind("materialize", sel(GroupNameFilter.materializeFilter), MaterializePlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL,
                java.util.Set.of(PlanKind.Output.TARGET, PlanKind.Output.DOCUMENT_STORE)));
        registerPlan(new PlanKind("i18n", sel(GroupNameFilter.i18nFilter), I18nPlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, java.util.Set.of(PlanKind.Output.TARGET)));
        registerPlan(new PlanKind("vectorize", sel(GroupNameFilter.vectorizeFilter), VectorizePlanAction::create,
                ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL,
                java.util.Set.of(PlanKind.Output.TARGET, PlanKind.Output.EMBEDDING_PROVIDER)));
    }
}
