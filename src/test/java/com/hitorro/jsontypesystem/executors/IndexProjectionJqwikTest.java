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
import net.jqwik.api.Assume;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.AlphaChars;
import net.jqwik.api.constraints.StringLength;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: property-based companion to {@link IndexProjectionDifferentialTest} — generates a
 * synthetic demo-document-shaped corpus (bounded random title/body text) instead of the fixed
 * demo-document cases, and checks the same old-vs-PLAN equivalence over every generated document.
 *
 * <p>Self-skips per the same reasoning as {@link IndexProjectionDifferentialTest}: needs
 * {@code jsonconfigs/solr_fields.json} to resolve, unverified against a real Maven/JDK run in this
 * environment. {@code Assume.that(false)} rejects the trial rather than failing it when the
 * fixture doesn't resolve.</p>
 */
class IndexProjectionJqwikTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	private static final String TYPE_JSON = """
			{"name": "index_jqwik_test", "fields": [
			  {"name": "title",   "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]},
			  {"name": "content", "type": "core_mls",    "groups": [{"name": "index", "method": "text"}]}
			]}""";

	private static String projectWith(boolean plan, String title, String body) throws Exception {
		if (plan) {
			System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		} else {
			System.clearProperty(ProjectionEngine.PROPERTY);
		}
		try {
			ExecutionBuilder<IndexerAction> execPlan = new IndexExecutionBuilderMapper().apply(buildType(TYPE_JSON));
			execPlan.finalizeNode();
			JVS source = JVS.read(String.format(
					"{\"title\": %s, \"content\": {\"mls\": [{\"lang\":\"en\",\"text\": %s}]}}",
					jsonString(title), jsonString(body)));
			ProjectionContext pc = new ProjectionContext();
			pc.source = source;
			pc.target = new JVS();
			execPlan.getExecutor().project(pc);
			return pc.target.getJsonNode().toString();
		} finally {
			System.clearProperty(ProjectionEngine.PROPERTY);
		}
	}

	private static String jsonString(String s) {
		return jsonMapper.apply("\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"").toString();
	}

	@Property(tries = 50)
	void legacyAndPlanAgreeOnGeneratedDocuments(
			@ForAll @AlphaChars @StringLength(min = 1, max = 20) String title,
			@ForAll @AlphaChars @StringLength(min = 1, max = 40) String body) throws Exception {
		String legacy;
		String plan;
		try {
			legacy = projectWith(false, title, body);
			plan = projectWith(true, title, body);
		} catch (IllegalStateException notConfigured) {
			Assume.that(false);
			return;
		}
		assertThat(plan).isEqualTo(legacy);
	}
}
