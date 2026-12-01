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
import com.hitorro.jsontypesystem.testsupport.EngineFlag;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4 differential test for the index kind: legacy {@code IndexerAction} vs PLAN's
 * {@code PlanIndexerAction} must project the same document to the same target, with one documented
 * difference: legacy puts the source's own node into the target for object/array-valued fields, so
 * a later change to the source shows up in the already-projected target, while PLAN copies it.
 *
 * <p>Needs the core types and {@code jsonconfigs/solr_fields.json} under {@code HT_BIN}; skips via
 * {@link HtTestConfig#assumeIndexConfig()} when they are absent.</p>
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

	private EngineFlag engineFlag;

	@BeforeEach
	void setUp() {
		engineFlag = EngineFlag.save();
		HtTestConfig.assumeIndexConfig();
	}

	@AfterEach
	void restoreEngineFlag() {
		engineFlag.restore();
	}

	/** Projects {@code source} with a freshly built plan under the engine currently selected. */
	private static JVS project(JVS source) {
		ProjectionContext pc = new ProjectionContext();
		pc.source = source;
		pc.target = new JVS();
		ExecutionBuilder<IndexerAction> plan = new IndexExecutionBuilderMapper().apply(buildType(INDEXED_OBJECT_TYPE_JSON));
		plan.finalizeNode();
		plan.getExecutor().project(pc);
		return pc.target;
	}

	@Test
	@DisplayName("Legacy and PLAN produce the same target values")
	void scalarFieldsMatch() throws Exception {
		String payload = """
				{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"hello"}]}}""";

		EngineFlag.useLegacy();
		JVS legacy = project(JVS.read(payload));
		EngineFlag.usePlan();
		JVS plan = project(JVS.read(payload));

		assertThat(plan.getJsonNode().toString()).isEqualTo(legacy.getJsonNode().toString());
	}

	@Test
	@DisplayName("PLAN's target is a deep copy: changing the source after projection leaves it unchanged; "
			+ "legacy's target shares the source's nodes")
	void planDoesNotShareReferencesWithSource() throws Exception {
		String payload = """
				{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"original"}]}}""";

		EngineFlag.usePlan();
		JVS planSource = JVS.read(payload);
		JVS planTarget = project(planSource);
		String planBefore = planTarget.getJsonNode().toString();
		// The object-valued field really was projected, so the check below is not vacuous.
		assertThat(planBefore).contains("original");
		planSource.set("content.mls[0].text", "MUTATED");
		assertThat(planSource.getJsonNode().toString()).contains("MUTATED");
		assertThat(planTarget.getJsonNode().toString()).isEqualTo(planBefore);

		// The legacy engine, for the record: the same change reaches its target.
		EngineFlag.useLegacy();
		JVS legacySource = JVS.read(payload);
		JVS legacyTarget = project(legacySource);
		assertThat(legacyTarget.getJsonNode().toString()).isEqualTo(planBefore);
		legacySource.set("content.mls[0].text", "MUTATED");
		assertThat(legacyTarget.getJsonNode().toString()).contains("MUTATED");
	}
}
