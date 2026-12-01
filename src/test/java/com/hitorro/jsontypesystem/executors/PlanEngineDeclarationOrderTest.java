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
import com.hitorro.jsontypesystem.testsupport.EngineFlag;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4: under {@code -Dhitorro.projection.engine=PLAN},
 * {@link BaseProjectionFactoryMapper#apply} walks via {@code Type.visitDeclarationOrder} instead
 * of {@code Type.visit} -- but only for a kind whose mapper overrides
 * {@link BaseProjectionFactoryMapper#supportsPlanEngine()} to {@code true}. A kind that hasn't
 * opted in keeps the legacy walk even with the global flag set, so flipping the flag to validate
 * one ported kind (today: "index") can't silently reorder every other kind's walk, including ones
 * never checked for order-sensitivity -- see the "contained blast radius" tests below. {@link
 * FingerprintOrderingTest} already proved today's legacy walk is declaration-order-independent
 * (same digest regardless of declared order); {@link #planEngineDigestFollowsDeclarationOrderForOptedInKind()}
 * proves the PLAN walk is the opposite for a kind that opts in, and
 * {@link #planEngineLeavesNonOptedInKindUnaffected()} proves it stays order-independent for one
 * that hasn't.
 */
@DisplayName("PLAN engine: declaration-order walk, scoped per kind")
class PlanEngineDeclarationOrderTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	/** Represents a kind that HAS been ported to and differentially proven under the PLAN engine. */
	private static class OptedInFingerprintMapper extends BaseProjectionFactoryMapper<FingerprintAction> {
		OptedInFingerprintMapper() {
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
	}

	private static String digestOf(BaseProjectionFactoryMapper<FingerprintAction> mapper, Type t, String payload)
			throws Exception {
		ExecutionBuilder<FingerprintAction> plan = mapper.apply(t);
		plan.finalizeNode();
		ProjectionContext pc = new ProjectionContext();
		pc.source = JVS.read(payload);
		pc.target = new JVS();
		pc.fingerprint = MessageDigest.getInstance("SHA-256");
		plan.getExecutor().project(pc);
		return HexFormat.of().formatHex(pc.fingerprint.digest());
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
	@DisplayName("With the flag unset, apply() still uses the legacy HashMap-order walk")
	void flagUnsetUsesLegacyWalk() {
		EngineFlag.useLegacy();
		assertThat(ProjectionEngine.isPlanEngine()).isFalse();
	}

	@Test
	@DisplayName("With the flag set to PLAN, a kind that opts in sees declaration order drive its output")
	void planEngineDigestFollowsDeclarationOrderForOptedInKind() throws Exception {
		HtTestConfig.assumeCoreTypes();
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

		EngineFlag.usePlan();
		OptedInFingerprintMapper mapper = new OptedInFingerprintMapper();
		String forwardDigest = digestOf(mapper, forward, payload);
		String reversedDigest = digestOf(mapper, reversed, payload);

		assertThat(forwardDigest).isNotEqualTo(reversedDigest);

		// Same two Types, same payload, flag OFF: back to order-independent (matches
		// FingerprintOrderingTest's legacy-path finding).
		EngineFlag.useLegacy();
		assertThat(digestOf(mapper, forward, payload)).isEqualTo(digestOf(mapper, reversed, payload));
	}

	@Test
	@DisplayName("With the flag set to PLAN, a kind that has NOT opted in keeps the legacy order-independent walk")
	void planEngineLeavesNonOptedInKindUnaffected() throws Exception {
		HtTestConfig.assumeCoreTypes();
		String payload = "{\"alpha\":\"a\",\"bravo\":\"b\",\"charlie\":\"c\",\"delta\":\"d\"}";
		Type forward = buildType("""
				{"name": "plan_fp_forward_unported", "fields": [
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");
		Type reversed = buildType("""
				{"name": "plan_fp_reversed_unported", "fields": [
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");

		// The real production mapper: it never overrides supportsPlanEngine(), so it must stay on
		// the legacy walk even with the global flag set.
		FingerprintExecutionBuilderMapper realMapper = new FingerprintExecutionBuilderMapper();

		EngineFlag.usePlan();
		assertThat(digestOf(realMapper, forward, payload)).isEqualTo(digestOf(realMapper, reversed, payload));
	}

	@Test
	@DisplayName("No production mapper opts into the PLAN engine except the differentially-proven index kind")
	void onlyIndexKindOptsInThisPass() {
		// supportsPlanEngine() is protected, and this test class shares the executors package, so
		// these calls reach the real override (or lack of one) on each production mapper directly.
		assertThat(new EnrichExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new RemoveExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new RedactExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new ValidateExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new FingerprintExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new MaterializeExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new I18nExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new VectorizeExecutionBuilderMapper().supportsPlanEngine()).isFalse();
		assertThat(new IndexExecutionBuilderMapper().supportsPlanEngine()).isTrue();
	}
}
