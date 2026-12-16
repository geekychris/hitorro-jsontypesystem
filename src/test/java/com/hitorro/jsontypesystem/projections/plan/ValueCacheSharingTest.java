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

import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.JVSValidator;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.RedactAction.RedactionFailedException;
import com.hitorro.jsontypesystem.projections.EmbeddingProvider;
import com.hitorro.jsontypesystem.projections.HashingEmbeddingProvider;
import com.hitorro.jsontypesystem.testsupport.EngineFlag;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.hitorro.jsontypesystem.projections.plan.PlanTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** The walk-scoped cache: a path is read from the document once, and an editor write invalidates it. */
@DisplayName("Value cache sharing")
class ValueCacheSharingTest {

	private static final class CountingJvs extends JVS {
		final Map<String, Integer> reads = new HashMap<>();

		CountingJvs(String json) {
			super(JVS.read(json).getJsonNode());
		}

		@Override
		public JsonNode get(Propaccess pa) throws PropaccessError {
			reads.merge(pa.toString(), 1, Integer::sum);
			return super.get(pa);
		}
	}

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	@Test
	@DisplayName("validate + index read each path once")
	void validatePlusIndexReadOnce() {
		HtTestConfig.assumeIndexConfig();
		CountingJvs doc = new CountingJvs(DEMO_FULL);
		ProjectionRunner.runFused(List.of("validate", "index"), type(), doc,
				PlanOutputs.create().editSource(doc).violations(new ViolationCollector()).target(new JVS()), TagSelection.ALL);
		assertThat(doc.reads.get("title")).isEqualTo(1);
		assertThat(doc.reads.get("count")).isEqualTo(1);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	@Test
	@DisplayName("a later kind sees an earlier kind's edit; the edit invalidated the cached path")
	void editInvalidates() {
		Type t = typeOf("""
				{"name": "cache_t", "fields": [
				  {"name": "a", "type": "core_string", "groups": [{"name": "first"}, {"name": "second"}]}]}""");
		List<String> seen = new ArrayList<>();
		PlanKind first = new PlanKind("first", (Predicate<BaseT>) (Predicate) new GroupNameFilter("first"),
				(f, g, p) -> (pc, path, m, l) -> {
					seen.add("first:" + pc.read(path).asString());
					pc.editSet(path.toString(), JsonNodeFactory.instance.stringNode("edited"));
				}, ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, Set.of(PlanKind.Output.EDITOR));
		PlanKind second = new PlanKind("second", (Predicate<BaseT>) (Predicate) new GroupNameFilter("second"),
				(f, g, p) -> (pc, path, m, l) -> seen.add("second:" + pc.read(path).asString()),
				ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, Set.of());
		CountingJvs doc = new CountingJvs("{\"a\":\"orig\"}");
		ProjectionRunner.runKinds(List.of(first, second), t, doc, PlanOutputs.create().editSource(doc), TagSelection.ALL);
		assertThat(seen).containsExactly("first:orig", "second:edited");
		assertThat(doc.reads.get("a")).as("read before the edit and again after it").isEqualTo(2);
	}

	@Test
	@DisplayName("ValueCache unit: caches nulls, invalidates a path and its descendants only")
	void unit() {
		CountingJvs doc = new CountingJvs("{\"a\":{\"b\":1},\"ab\":2}");
		ValueCache cache = new ValueCache();
		Propaccess ab = new Propaccess("a.b");
		assertThat(cache.read(doc, ab)).isNotNull();
		cache.read(doc, ab);
		cache.read(doc, new Propaccess("missing"));
		cache.read(doc, new Propaccess("missing"));
		cache.read(doc, new Propaccess("ab"));
		assertThat(doc.reads).containsEntry("a.b", 1).containsEntry("missing", 1).containsEntry("ab", 1);
		cache.invalidate("a");
		cache.read(doc, ab);
		cache.read(doc, new Propaccess("ab"));
		assertThat(doc.reads).containsEntry("a.b", 2).containsEntry("ab", 1);
	}
}
