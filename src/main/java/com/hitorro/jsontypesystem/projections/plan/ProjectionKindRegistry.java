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
import com.hitorro.util.core.iterator.mappers.BaseMapper;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * HITORRO-4: the single place a projection kind registers itself. {@code Type.java}'s static block
 * no longer lists kinds one by one — it just loops over {@link #registeredNames()} and wires each
 * into {@code Type.projectionCache} via {@link #mapperFor}, so a new kind (in this module or, as
 * hitorro-index's {@code LuceneExecutionBuilderMapper} does for "lucene", in a downstream one) is
 * added with a single {@link #register} call and zero edits to {@code Type.java}.
 *
 * <p>All nine of today's jsontypesystem-level kinds are pre-registered below, reusing their
 * existing {@code ExecutorFactory}/{@code ExecutorAction} classes unchanged — this registry only
 * changes *how a plan gets compiled and cached* (via {@link BaseProjectionFactoryMapper#apply},
 * which already picks declaration-order-vs-legacy and a shared-by-name cache), not what each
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

    public static Registration get(String name) {
        return REGISTRATIONS.get(name);
    }

    public static boolean isRegistered(String name) {
        return REGISTRATIONS.containsKey(name);
    }

    /** Every kind name currently registered — what {@code Type.java}'s static block iterates. */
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
     * The mapper {@code Type.java}'s static block hands to {@code ExecutionBuilderCacheMapper.ebcm}
     * for a registered kind — the same object {@link #compile} uses, so both ultimately share one
     * {@link Type#getExecBuilderCache} entry keyed by {@code name}.
     */
    public static BaseMapper<Type, ExecutionBuilder> mapperFor(String kindName) {
        return new RegistryDrivenMapper(requireRegistration(kindName));
    }

    /**
     * Compiles (or fetches, if already compiled for this {@link Type}) the plan for a registered
     * kind, via the same shared-by-name {@link Type#getExecBuilderCache} every other caller uses —
     * including {@code Type.projectionCache.get(kindName)}, which resolves to the exact same cache
     * since both key off the plain kind name.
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
        register("fingerprint", () -> (Predicate<BaseT>) GroupNameFilter.fingerprintFilter, FingerprintFactory::new, ErrorPolicy.SKIP);
        register("materialize", () -> (Predicate<BaseT>) GroupNameFilter.materializeFilter, MaterializeFactory::new, ErrorPolicy.SKIP);
        register("i18n", () -> (Predicate<BaseT>) GroupNameFilter.i18nFilter, I18nFactory::new, ErrorPolicy.SKIP);
        register("vectorize", () -> (Predicate<BaseT>) GroupNameFilter.vectorizeFilter, VectorizeFactory::new, ErrorPolicy.SKIP);
    }
}
