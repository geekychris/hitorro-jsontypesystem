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
package com.hitorro.jsontypesystem;

import com.hitorro.jsontypesystem.executors.EnrichAction;
import com.hitorro.jsontypesystem.executors.EnrichExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.jsontypesystem.executors.RemoveExecutionBuilderMapper;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.core.events.cache.HashCache;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: {@link Type#getExecBuilderCache} used to construct a new {@link HashCache} on every
 * call, so a caller that builds its mapper per request rebuilt its plan every time. It now shares
 * one cache per name and mapper (mapper class plus predicate class): the same name with the same
 * kind of mapper reuses the cache, while a different mapper under the same name gets its own, so a
 * caller can never be handed plans built by someone else's mapper.
 */
@DisplayName("Type.getExecBuilderCache shares one cache per name and mapper")
class ExecBuilderCacheTest {

	private static String uniqueName(String base) {
		return base + "-" + System.identityHashCode(new Object());
	}

	@Test
	@DisplayName("Same name, different instances of the same mapper class: the same cache")
	void sameNameSameCacheAcrossCalls() {
		String name = uniqueName("exec-builder-cache-test");

		HashCache<Type, ExecutionBuilder> first = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> second = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());

		assertThat(second).isSameAs(first);
	}

	@Test
	@DisplayName("Different names get different caches")
	void differentNamesDifferentCaches() {
		String base = uniqueName("exec-builder-cache-test-distinct");

		HashCache<Type, ExecutionBuilder> a = Type.getExecBuilderCache(base + "-a", new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> b = Type.getExecBuilderCache(base + "-b", new EnrichExecutionBuilderMapper());

		assertThat(a).isNotSameAs(b);
	}

	@Test
	@DisplayName("Same name, different mapper classes: separate caches")
	void sameNameDifferentMapperClassesDoNotShare() {
		String name = uniqueName("exec-builder-cache-test-clash");

		HashCache<Type, ExecutionBuilder> enrich = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> remove = Type.getExecBuilderCache(name, new RemoveExecutionBuilderMapper());

		assertThat(remove).isNotSameAs(enrich);
		assertThat(Type.getExecBuilderCache(name, new RemoveExecutionBuilderMapper())).isSameAs(remove);
	}

	@Test
	@DisplayName("Same name and mapper class, different predicate class: separate caches")
	void sameNameDifferentPredicateClassesDoNotShare() {
		String name = uniqueName("exec-builder-cache-test-predicate");
		EnrichExecutionBuilderMapper everything = new EnrichExecutionBuilderMapper();
		everything.setPredicate(b -> true);

		HashCache<Type, ExecutionBuilder> plain = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> custom = Type.getExecBuilderCache(name, everything);

		assertThat(custom).isNotSameAs(plain);
	}

	@Test
	@DisplayName("The plan from each cache is built by that cache's own mapper")
	void eachCacheBuildsWithItsOwnMapper() throws Exception {
		HtTestConfig.assumeCoreTypes();
		String name = uniqueName("exec-builder-cache-test-plans");
		Type t = new Type();
		t.init(new String2JsonMapper().apply("""
				{"name": "exec_builder_cache_plans", "fields": [
				  {"name": "secret", "type": "core_string", "groups": [{"name": "enrich", "method": "text"}]}
				]}"""));

		// Ask for the enrich cache first: under the old name-only key the remove caller below would
		// then have been handed this cache, and its "remove" would have left the field alone.
		ExecutionBuilder<EnrichAction> enrichPlan = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper()).get(t);
		ExecutionBuilder removePlan = Type.getExecBuilderCache(name, new RemoveExecutionBuilderMapper()).get(t);
		assertThat(removePlan).isNotSameAs(enrichPlan);

		JVS doc = JVS.read("{\"secret\": \"classified\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		removePlan.getExecutor().project(pc);
		assertThat(doc.getString("secret")).isNullOrEmpty();
	}
}
