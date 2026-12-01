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
package com.hitorro.jsontypesystem.executors;

import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;
import com.hitorro.jsontypesystem.testsupport.EngineFlag;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.core.events.cache.HashCache;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shared plan cache ({@link Type#getExecBuilderCache}) serves the plan built under the engine
 * that is active now, so {@code hitorro.projection.engine} can be changed while the JVM runs, even
 * for a caller that keeps the cache it was handed (as {@code JVSLuceneIndexWriter} does).
 */
@DisplayName("Plan cache follows a runtime switch of the projection engine")
class PlanCacheEngineSwitchTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	/** An opted-in kind that remembers which engine each plan it built was built under. */
	private static class RecordingMapper extends BaseProjectionFactoryMapper<FingerprintAction> {
		final Map<ExecutionBuilder, Boolean> builtUnderPlan = new IdentityHashMap<>();

		RecordingMapper() {
			predicate = (Predicate<BaseT>) GroupNameFilter.fingerprintFilter;
		}

		@Override
		protected boolean supportsPlanEngine() {
			return true;
		}

		@Override
		public ExecutionBuilder<FingerprintAction> getFactory() {
			return new ExecutionBuilder<>(new FingerprintFactory());
		}

		@Override
		public ExecutionBuilder apply(Type type) {
			ExecutionBuilder b = super.apply(type);
			builtUnderPlan.put(b, usePlanEngine());
			return b;
		}
	}

	private EngineFlag engineFlag;

	@BeforeEach
	void saveEngineFlag() {
		engineFlag = EngineFlag.save();
	}

	@AfterEach
	void restoreEngineFlag() {
		engineFlag.restore();
	}

	@Test
	@DisplayName("Switching engines between calls on one cache gives each engine its own plan")
	void cacheKeepsOnePlanPerEngine() {
		HtTestConfig.assumeCoreTypes();
		Type type = new Type();
		type.init(jsonMapper.apply("""
				{"name": "plan_cache_switch", "fields": [
				  {"name": "alpha", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo", "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}"""));
		RecordingMapper mapper = new RecordingMapper();
		HashCache<Type, ExecutionBuilder> cache = Type.getExecBuilderCache("plan-cache-switch-test", mapper);

		EngineFlag.useLegacy();
		ExecutionBuilder legacy = cache.get(type);
		assertThat(mapper.builtUnderPlan.get(legacy)).isFalse();
		assertThat(cache.get(type)).as("legacy plan is cached").isSameAs(legacy);

		EngineFlag.usePlan();
		assertThat(ProjectionEngine.isPlanEngine()).isTrue();
		ExecutionBuilder plan = cache.get(type);
		assertThat(plan).isNotSameAs(legacy);
		assertThat(mapper.builtUnderPlan.get(plan)).as("built under PLAN").isTrue();
		assertThat(cache.get(type)).as("PLAN plan is cached").isSameAs(plan);

		EngineFlag.useLegacy();
		assertThat(cache.get(type)).as("back to the legacy plan").isSameAs(legacy);
		assertThat(mapper.builtUnderPlan).hasSize(2);
	}
}
