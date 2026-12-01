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

import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4 asks to "prove [fingerprint ordering] first" before listing engine-driven digest
 * changes as an allowed PLAN-vs-legacy difference. This pins what today's ordering actually is.
 *
 * <p>{@code Type.fields} and {@code Field.groups} (see {@code Type.java}, {@code Field.java}) are
 * plain {@code HashMap}s, iterated by {@code Type.visit}/{@code Field.visit} without any
 * declaration-order tracking. {@link FingerprintAction}'s own class Javadoc claims "field order in
 * the type definition still influences the hash" — this test checks that claim directly by
 * building the same field set in two different declaration orders and comparing digests.
 *
 * <p>{@code HashMap} iteration order for a fixed key set is a deterministic function of each key's
 * {@code hashCode()} and the table's bucket count — not of insertion order — so the expectation
 * going in is that the two digests come out <em>equal</em>, i.e. the Javadoc's claim does not hold
 * for same-named fields reordered in JSON. (It could still be true in the more fragile sense that
 * *renaming* a field, or a supertype merge changing insertion counts enough to trigger a resize,
 * changes bucket layout — that's a different, pre-existing fragility this test doesn't probe.)
 * Whichever way it actually resolves, it settles whether "fingerprint order changes under PLAN" is
 * a real behavior change or a cosmetic one, per the ticket's own "prove that first" instruction.
 */
@DisplayName("Fingerprint ordering: does JSON field declaration order affect the digest today?")
class FingerprintOrderingTest {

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

	private static String digestOf(Type t, JVS doc) throws Exception {
		ExecutionBuilder<FingerprintAction> plan = new FingerprintExecutionBuilderMapperForTest().apply(t);
		plan.finalizeNode();
		ProjectionContext pc = new ProjectionContext();
		pc.source = doc;
		pc.target = new JVS();
		pc.fingerprint = MessageDigest.getInstance("SHA-256");
		plan.getExecutor().project(pc);
		return HexFormat.of().formatHex(pc.fingerprint.digest());
	}

	@Test
	@DisplayName("Same fields, declared in reverse JSON order, produce the SAME digest today "
			+ "(HashMap iteration order does not follow declaration order)")
	void declarationOrderDoesNotAffectDigestToday() throws Exception {
		Type forward = buildType("""
				{"name": "fp_order_forward", "fields": [
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");
		Type reversed = buildType("""
				{"name": "fp_order_reversed", "fields": [
				  {"name": "delta",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "charlie", "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "bravo",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "alpha",   "type": "core_string", "groups": [{"name": "fingerprint"}]}
				]}""");

		String payload = "{\"alpha\":\"a\",\"bravo\":\"b\",\"charlie\":\"c\",\"delta\":\"d\"}";
		String forwardDigest = digestOf(forward, JVS.read(payload));
		String reversedDigest = digestOf(reversed, JVS.read(payload));

		// Same field names, same values, declared in the opposite order — HashMap-keyed
		// iteration gives both Types the same walk order regardless. If this ever starts
		// failing, Type.fields/Field.groups stopped being plain HashMaps and the PLAN
		// engine's "fingerprint order may change" difference needs to be revisited.
		assertThat(forwardDigest).isEqualTo(reversedDigest);
	}

	/** Builds a fingerprint ExecutionBuilder directly, without Type.projectionCache's shared cache. */
	private static class FingerprintExecutionBuilderMapperForTest extends BaseProjectionFactoryMapper<FingerprintAction> {
		FingerprintExecutionBuilderMapperForTest() {
			predicate = (java.util.function.Predicate<com.hitorro.jsontypesystem.BaseT>)
					com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter.fingerprintFilter;
		}

		@Override
		public ExecutionBuilder<FingerprintAction> getFactory() {
			return new ExecutionBuilder<>(new FingerprintFactory());
		}
	}
}
