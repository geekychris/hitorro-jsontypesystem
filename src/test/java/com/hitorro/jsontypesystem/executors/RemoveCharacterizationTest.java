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
 * HITORRO-4: pins the "remove" projection's behavior before and after the
 * {@code RemoveExecutionBuilderMapper.me} fix.
 *
 * <p>Before this ticket, {@code RemoveExecutionBuilderMapper.me = new EnrichExecutionBuilderMapper()}
 * (see git history), so any caller resolving the "remove" kind via that singleton — e.g.
 * {@code Type.projectionCache.get("remove")} — silently ran {@link EnrichAction} (a no-op read-touch)
 * instead of {@link RemoveAction} (null-out). {@link #preFixBehaviorWasEnrichNoOp()} documents that
 * historical behavior directly against {@link EnrichExecutionBuilderMapper} (unchanged by this fix,
 * so it remains a faithful stand-in for what {@code .me} used to resolve to).
 * {@link #meNowActuallyRemoves()} pins the corrected behavior of the fixed singleton.</p>
 */
@DisplayName("Remove projection (RemoveExecutionBuilderMapper.me characterization)")
class RemoveCharacterizationTest {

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
	@DisplayName("Historical bug, for the record: an Enrich-mapper-driven plan never nulls the field")
	void preFixBehaviorWasEnrichNoOp() throws Exception {
		Type t = buildType("""
				{"name": "remove_test_legacy", "fields": [
				  {"name": "secret", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");
		// Stand-in for what RemoveExecutionBuilderMapper.me used to equal.
		ExecutionBuilder<EnrichAction> plan = new EnrichExecutionBuilderMapper().apply(t);
		plan.finalizeNode();

		JVS doc = JVS.read("{\"secret\": \"classified\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		plan.getExecutor().project(pc);

		// No-op: EnrichAction only reads the path, it never writes.
		assertThat(doc.getString("secret")).isEqualTo("classified");
	}

	@Test
	@DisplayName("Fixed: RemoveExecutionBuilderMapper.me now resolves to itself and actually nulls the field")
	void meNowActuallyRemoves() throws Exception {
		// RemoveExecutionBuilderMapper's own predicate selects "enrich"-tagged groups (a pre-existing,
		// separately-tracked oddity noted in its constructor comment — not touched by this ticket, which
		// scoped the fix to the `.me` self-reference only).
		Type t = buildType("""
				{"name": "remove_test_fixed", "fields": [
				  {"name": "secret", "type": "core_string",
				   "groups": [{"name": "enrich", "method": "text"}]}
				]}""");

		@SuppressWarnings("unchecked")
		ExecutionBuilder<RemoveAction> plan = RemoveExecutionBuilderMapper.me.apply(t);
		plan.finalizeNode();

		JVS doc = JVS.read("{\"secret\": \"classified\"}");
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		plan.getExecutor().project(pc);

		// RemoveAction sets the path to a JSON null; getString() on a null/absent node reads back
		// as Java null either way, so this doesn't depend on exactly how set(path, null) represents it.
		assertThat(doc.getString("secret")).isNotEqualTo("classified").isNullOrEmpty();
	}
}
