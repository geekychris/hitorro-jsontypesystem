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

import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * HITORRO-4 differential test for the index kind: legacy {@code IndexerAction} vs PLAN's
 * {@code PlanIndexerAction} must project the same demo-document-shaped payload to the same target
 * shape/values, with exactly one documented difference — legacy stores the source's own node by
 * reference for object/array-valued fields (so mutating the source after projection also changes
 * the already-projected target), while PLAN copies the value.
 *
 * <p>Needs {@code jsonconfigs/solr_fields.json} to resolve via the classpath-fallback config base
 * (see {@code ProjectionIntegrationTest}'s Javadoc) for {@code IndexerAction}/{@code
 * PlanIndexerAction} to resolve a field type at all — both now fail loudly instead of NPE-ing if it
 * doesn't, so this test self-skips via {@link #indexPlanAvailable()} rather than failing outright
 * in an environment where that fixture doesn't resolve (unverified without a real Maven run).</p>
 */
@DisplayName("Index projection: legacy vs PLAN (differential)")
class IndexProjectionDifferentialTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	private static final String INDEXED_OBJECT_TYPE_JSON = """
			{"name": "index_diff_test", "fields": [
			  {"name": "title",   "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]},
			  {"name": "content", "type": "core_mls",    "groups": [{"name": "index", "method": "text"}]}
			]}""";

	private static boolean indexPlanAvailable() {
		try {
			ExecutionBuilder<IndexerAction> plan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
			plan.finalizeNode();
			return true;
		} catch (IllegalStateException notConfigured) {
			return false;
		}
	}

	@AfterEach
	void clearFlag() {
		System.clearProperty(ProjectionEngine.PROPERTY);
	}

	@Test
	@DisplayName("Legacy and PLAN produce the same target values for scalar fields")
	void scalarFieldsMatch() throws Exception {
		assumeTrue(indexPlanAvailable(), "solr_fields.json fixture did not resolve in this environment");

		String payload = """
				{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"hello"}]}}""";

		JVS legacySource = JVS.read(payload);
		ProjectionContext legacyPc = new ProjectionContext();
		legacyPc.source = legacySource;
		legacyPc.target = new JVS();
		ExecutionBuilder<IndexerAction> legacyPlan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
		legacyPlan.finalizeNode();
		legacyPlan.getExecutor().project(legacyPc);

		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		JVS planSource = JVS.read(payload);
		ProjectionContext planPc = new ProjectionContext();
		planPc.source = planSource;
		planPc.target = new JVS();
		ExecutionBuilder<IndexerAction> planPlan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
		planPlan.finalizeNode();
		planPlan.getExecutor().project(planPc);

		assertThat(planPc.target.getJsonNode().toString()).isEqualTo(legacyPc.target.getJsonNode().toString());
	}

	@Test
	@DisplayName("Documented difference: mutating the source after projection only leaks into the "
			+ "target under the legacy engine, not PLAN")
	void planDoesNotShareReferencesWithSource() throws Exception {
		assumeTrue(indexPlanAvailable(), "solr_fields.json fixture did not resolve in this environment");

		String payload = """
				{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"original"}]}}""";

		// Legacy: IndexerAction stores pc.source's own ObjectNode for the "content" field by
		// reference (on.set(field, val)); mutating the source after the fact leaks through.
		JVS legacySource = JVS.read(payload);
		ProjectionContext legacyPc = new ProjectionContext();
		legacyPc.source = legacySource;
		legacyPc.target = new JVS();
		ExecutionBuilder<IndexerAction> legacyPlan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
		legacyPlan.finalizeNode();
		legacyPlan.getExecutor().project(legacyPc);
		legacySource.set("content.mls[0].text", "MUTATED");
		assertThat(legacyPc.target.getJsonNode().get("content").toString()).contains("MUTATED");

		// PLAN: PlanIndexerAction writes a deep copy via JvsIndexSink; the same mutation does not
		// leak through.
		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		JVS planSource = JVS.read(payload);
		ProjectionContext planPc = new ProjectionContext();
		planPc.source = planSource;
		planPc.target = new JVS();
		ExecutionBuilder<IndexerAction> planPlan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
		planPlan.finalizeNode();
		planPlan.getExecutor().project(planPc);
		planSource.set("content.mls[0].text", "MUTATED");
		assertThat(planPc.target.getJsonNode().get("content").toString()).doesNotContain("MUTATED");
	}
}
