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
import com.hitorro.util.json.String2JsonMapper;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: pins {@link EnrichAction}'s current behavior — reading the path to "touch" it, but
 * never writing anything — before any engine change. {@code EnrichAction} is the mapper that
 * {@code RemoveExecutionBuilderMapper.me} used to incorrectly delegate to (see
 * {@link RemoveCharacterizationTest}), so this also documents exactly what that bug's actual
 * runtime behavior was.
 */
@DisplayName("Enrich projection (EnrichAction characterization)")
class EnrichCharacterizationTest {

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	@Test
	@DisplayName("Enrich touches the field but never changes its value")
	void enrichIsReadOnlyTouch() throws Exception {
		Type t = buildType("""
				{"name": "enrich_test", "fields": [
				  {"name": "value", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");
		ExecutionBuilder<EnrichAction> plan = new EnrichExecutionBuilderMapper().apply(t);
		plan.finalizeNode();

		JVS doc = JVS.read("{\"value\": \"hello world\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		plan.getExecutor().project(pc);

		assertThat(doc.getString("value")).isEqualTo("hello world");
		// Enrich never writes to pc.target either.
		assertThat(pc.target.getJsonNode().size()).isZero();
	}

	@Test
	@DisplayName("Enrich on a missing field is a no-op, not an error")
	void enrichOnMissingFieldIsSilent() throws Exception {
		Type t = buildType("""
				{"name": "enrich_test_missing", "fields": [
				  {"name": "value", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");
		ExecutionBuilder<EnrichAction> plan = new EnrichExecutionBuilderMapper().apply(t);
		plan.finalizeNode();

		JVS doc = JVS.read("{}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		plan.getExecutor().project(pc);

		assertThat(doc.getJsonNode().get("value")).isNull();
	}
}
