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
import com.hitorro.jsontypesystem.projections.HashingEmbeddingProvider;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.lifecycle.AddLifecycleHook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

import static com.hitorro.jsontypesystem.projections.plan.PlanTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fingerprint: the byte layout is legacy's. Legacy feeds fields in HashMap order, PLAN in
 * declaration order (FingerprintOrderProofTest), so the digests are compared on a type whose
 * declaration order IS legacy's order; the all-kinds type is checked against a reference feed.
 */
@DisplayName("Fingerprint: legacy vs PLAN (differential)")
class FingerprintPlanDifferentialTest {

	private static final List<String> NAMES = List.of("alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "golf");

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	private static String typeJson(List<String> names) {
		StringBuilder sb = new StringBuilder("{\"name\":\"fp_diff\",\"fields\":[");
		for (int i = 0; i < names.size(); i++) {
			sb.append(i > 0 ? "," : "").append("{\"name\":\"").append(names.get(i))
					.append("\",\"type\":\"core_string\",\"groups\":[{\"name\":\"fingerprint\"}]}");
		}
		return sb.append("]}").toString();
	}

	private static String legacyHex(com.hitorro.jsontypesystem.Type t, JVS doc) throws Exception {
		java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
		legacy(fingerprint(), t, doc, pc -> pc.fingerprint = md);
		return java.util.HexFormat.of().formatHex(md.digest());
	}

	private static String planHex(com.hitorro.jsontypesystem.Type t, JVS doc) {
		FingerprintCollector fc = new FingerprintCollector();
		ProjectionRunner.run("fingerprint", t, doc, PlanOutputs.create().fingerprint(fc), TagSelection.ALL);
		return fc.hex();
	}

	private static String doc(long seed) {
		java.util.Random r = new java.util.Random(seed);
		ObjectNode o = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
		for (String n : NAMES) {
			int roll = r.nextInt(4);
			if (roll == 0) {
				o.put(n, "v" + r.nextInt(1000));
			} else if (roll == 1) {
				o.putNull(n);
			} else if (roll == 2) {
				o.put(n, "");
			}
		}
		return o.toString();
	}

	/** Names declared in the order legacy walks them, so legacy order == declaration order. */
	private static List<String> legacyOrdered() {
		List<String> seen = new ArrayList<>();
		com.hitorro.jsontypesystem.executors.ExecutorFactory<com.hitorro.jsontypesystem.executors.ExecutorAction> rec =
				(f, g, p) -> {
					seen.add(p.getPath());
					return (pc, path, isMulti, lang) -> { };
				};
		com.hitorro.jsontypesystem.executors.ExecutionBuilder<com.hitorro.jsontypesystem.executors.ExecutorAction> b =
				new com.hitorro.jsontypesystem.executors.ExecutionBuilder<>(rec);
		@SuppressWarnings("unchecked")
		java.util.function.Predicate<com.hitorro.jsontypesystem.BaseT> sel =
				(java.util.function.Predicate<com.hitorro.jsontypesystem.BaseT>) com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter.fingerprintFilter;
		typeOf(typeJson(NAMES)).visit(b, sel, new com.hitorro.util.json.keys.propaccess.Propaccess(""));
		return seen;
	}

	@Property(tries = 60)
	@AddLifecycleHook(com.hitorro.jsontypesystem.testsupport.RequiresCoreTypes.class)
	void generatedDigestsMatchWhenOrdersCoincide(@ForAll long seed) throws Exception {
		com.hitorro.jsontypesystem.Type t = typeOf(typeJson(legacyOrdered()));
		String json = doc(seed);
		assertThat(planHex(t, JVS.read(json))).isEqualTo(legacyHex(t, JVS.read(json)));
	}

	@Test
	@DisplayName("demo documents on the all-kinds type: PLAN digest equals a declaration-order reference feed")
	void demoMatchesReferenceFeed() {
		for (String json : DEMO_DOCS) {
			JVS d = JVS.read(json);
			FingerprintCollector ref = new FingerprintCollector();
			for (String path : List.of("title", "count", "body", "tags[0]", "tags[1]")) {
				// declaration order: title, count, body, tags (a vector field: one entry per element)
				if (path.startsWith("tags[")) {
					JsonNode tags = d.get("tags");
					int i = Integer.parseInt(path.substring(5, path.length() - 1));
					if (tags == null || !tags.isArray() || i >= tags.size()) {
						continue;
					}
				}
				ref.add(path, d.get(path));
			}
			assertThat(planHex(type(), JVS.read(json))).isEqualTo(ref.hex());
		}
	}
}
