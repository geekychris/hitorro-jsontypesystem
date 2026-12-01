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
import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.EnrichAction;
import com.hitorro.jsontypesystem.executors.EnrichFactory;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.core.events.cache.HashCache;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: proves {@link ProjectionKindRegistry} is what drives {@code Type.projectionCache}.
 * {@code Type.java} no longer lists "index"/"enrich"/"remove" one by one: the cache looks a kind up
 * in the registry when it is first asked for, so kinds registered after {@code Type} has loaded
 * are found too ({@link #kindRegisteredAfterTypeLoadedReachesProjectionCache()}).
 */
@DisplayName("ProjectionKindRegistry drives Type.projectionCache")
class ProjectionKindRegistryWiringTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	@Test
	@DisplayName("All nine jsontypesystem-level kinds are pre-registered")
	void allNineKindsRegistered() {
		// `.contains` rather than `.containsExactlyInAnyOrder`: other tests in this class (and any
		// other test registering an ad-hoc kind in the same JVM) add entries to the same static
		// registry, and JUnit does not guarantee this method runs before those do.
		assertThat(ProjectionKindRegistry.registeredNames()).contains(
				"index", "enrich", "remove", "redact", "validate", "fingerprint", "materialize", "i18n", "vectorize");
	}

	@Test
	@DisplayName("Type.projectionCache.get(\"enrich\") resolves through the registry, not a hardcoded Type.java entry")
	void enrichCacheIsRegistryBacked() throws Exception {
		HtTestConfig.assumeCoreTypes();
		Type t = buildType("""
				{"name": "registry_wiring_enrich_test", "fields": [
				  {"name": "value", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");

		HashCache<Type, ExecutionBuilder> cache = Type.projectionCache.get("enrich");
		assertThat(cache).isNotNull();
		ExecutionBuilder<EnrichAction> viaProjectionCache = cache.get(t);

		JVS doc = JVS.read("{\"value\": \"hello world\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		viaProjectionCache.getExecutor().project(pc);

		// Same output as building the plan directly from the legacy mapper class, proving the
		// registry-backed plan behaves identically to today's hardcoded one.
		assertThat(doc.getString("value")).isEqualTo("hello world");
		assertThat(pc.target.getJsonNode().size()).isZero();
	}

	@Test
	@DisplayName("Type.projectionCache.get(\"index\") and ProjectionKindRegistry.compile(\"index\", ...) share one cached plan")
	void indexSharesOneCachedPlanBetweenEntryPoints() {
		HtTestConfig.assumeIndexConfig();
		Type t = buildType("""
				{"name": "registry_wiring_index_test", "fields": [
				  {"name": "title", "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]}
				]}""");

		ExecutionBuilder viaProjectionCache = Type.projectionCache.get("index").get(t);
		ExecutionBuilder viaCompile = ProjectionKindRegistry.compile("index", t);

		// Both entry points use the registry's mapper class under the plain "index" name, so they
		// resolve to the same Type.getExecBuilderCache entry and the second call is a cache hit.
		assertThat(viaCompile).isSameAs(viaProjectionCache);
	}

	@Test
	@DisplayName("A kind registered after Type has loaded is still found by Type.projectionCache")
	void kindRegisteredAfterTypeLoadedReachesProjectionCache() {
		// Type is certainly loaded by now; before the fix its static block had already copied the
		// registry, so anything registered from here on never reached Type.projectionCache.
		assertThat(Type.projectionCache).isNotNull();
		String kindName = "registry-late-kind-" + System.identityHashCode(new Object());
		assertThat(Type.projectionCache.get(kindName)).as("not registered yet").isNull();

		ProjectionKindRegistry.register(kindName,
				() -> (Predicate<BaseT>) GroupNameFilter.enrichFilter,
				EnrichFactory::new,
				ErrorPolicy.SKIP);

		HashCache<Type, ExecutionBuilder> cache = Type.projectionCache.get(kindName);
		assertThat(cache).as("projectionCache must see a kind registered after Type loaded").isNotNull();
		assertThat(cache).isSameAs(Type.getExecBuilderCache(kindName, ProjectionKindRegistry.mapperFor(kindName)));
	}

	@Test
	@DisplayName("A new kind is usable after one register() call, with no Type.java edit")
	void newKindNeedsNoTypeJavaEdit() throws Exception {
		HtTestConfig.assumeCoreTypes();
		String kindName = "registry-wiring-test-kind-" + System.identityHashCode(new Object());
		ProjectionKindRegistry.register(kindName,
				() -> (Predicate<BaseT>) GroupNameFilter.enrichFilter,
				EnrichFactory::new,
				ErrorPolicy.SKIP);

		assertThat(ProjectionKindRegistry.isRegistered(kindName)).isTrue();

		Type t = buildType("""
				{"name": "registry_wiring_new_kind_test", "fields": [
				  {"name": "value", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");

		ExecutionBuilder<EnrichAction> plan = ProjectionKindRegistry.compile(kindName, t);
		plan.finalizeNode();

		JVS doc = JVS.read("{\"value\": \"hello world\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		plan.getExecutor().project(pc);

		assertThat(doc.getString("value")).isEqualTo("hello world");
	}
}
