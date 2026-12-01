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
import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: under {@code -Dhitorro.projection.engine=PLAN},
 * {@link BaseProjectionFactoryMapper#apply} walks via {@code Type.visitDeclarationOrder} instead
 * of {@code Type.visit}. {@link FingerprintOrderingTest} already proved today's legacy walk is
 * declaration-order-independent (same digest regardless of declared order); this test proves the
 * PLAN walk is the opposite — declaration order now actually drives the digest, which is the one
 * documented engine difference for the fingerprint kind.
 */
@DisplayName("PLAN engine: declaration-order walk")
class PlanEngineDeclarationOrderTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	private static class FingerprintMapperForTest extends BaseProjectionFactoryMapper<FingerprintAction> {
		FingerprintMapperForTest() {
			predicate = (Predicate<BaseT>) GroupNameFilter.fingerprintFilter;
		}

		@Override
		public ExecutionBuilder<FingerprintAction> getFactory() {
			return new ExecutionBuilder<>(new FingerprintFactory());
		}
	}

	private static String digestOf(Type t, String payload) throws Exception {
		ExecutionBuilder<FingerprintAction> plan = new FingerprintMapperForTest().apply(t);
		plan.finalizeNode();
		ProjectionContext pc = new ProjectionContext();
		pc.source = JVS.read(payload);
		pc.target = new JVS();
		pc.fingerprint = MessageDigest.getInstance("SHA-256");
		plan.getExecutor().project(pc);
		return HexFormat.of().formatHex(pc.fingerprint.digest());
	}

	@AfterEach
	void clearFlag() {
		System.clearProperty(ProjectionEngine.PROPERTY);
	}

	@Test
	@DisplayName("With the flag unset, apply() still uses the legacy HashMap-order walk")
	void flagUnsetUsesLegacyWalk() {
		assertThat(ProjectionEngine.isPlanEngine()).isFalse();
	}

	@Test
	@DisplayName("With the flag set to PLAN, reordering declared fields changes the fingerprint digest")
	void planEngineDigestFollowsDeclarationOrder() throws Exception {
		String payload = "{\"alpha\":\"a\",\"bravo\":\"b\",\"charlie\":\"c\",\"delta\":\"d\"}";
		Type forward = buildType("""
				{"name": "plan_fp_forward", "fields": [
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");
		Type reversed = buildType("""
				{"name": "plan_fp_reversed", "fields": [
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");

		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		String forwardDigest = digestOf(forward, payload);
		String reversedDigest = digestOf(reversed, payload);

		assertThat(forwardDigest).isNotEqualTo(reversedDigest);

		// Same two Types, same payload, flag OFF: back to order-independent (matches
		// FingerprintOrderingTest's legacy-path finding).
		System.clearProperty(ProjectionEngine.PROPERTY);
		assertThat(digestOf(forward, payload)).isEqualTo(digestOf(reversed, payload));
	}
}
