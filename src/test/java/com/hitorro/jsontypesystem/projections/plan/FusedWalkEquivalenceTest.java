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
import java.util.function.Predicate;

/** A fused walk gives the same results as the same kinds run in separate walks, in request order, over one tree. */
@DisplayName("Fused walks")
class FusedWalkEquivalenceTest {

	@BeforeEach
	void setUp() {
		HtTestConfig.assumeIndexConfig();
	}

	@Test
	@DisplayName("enrich + index in one walk equals enrich then index in two")
	void enrichPlusIndex() {
		int compared = 0;
		for (String json : corpus(50)) {
			JVS seq = JVS.read(json);
			JVS seqTarget = new JVS();
			ProjectionRunner.run("enrich", type(), seq, PlanOutputs.create().editSource(seq), TagSelection.ALL);
			try {
				ProjectionRunner.run("index", type(), seq, PlanOutputs.create().target(seqTarget), TagSelection.ALL);
			} catch (ProjectionFailedException e) {
				// index is FAIL: a malformed MLS entry fails the document in both shapes
				JVS f = JVS.read(json);
				assertThatThrownBy(() -> ProjectionRunner.runFused(List.of("enrich", "index"), type(), f,
						PlanOutputs.create().editSource(f).target(new JVS()), TagSelection.ALL))
						.isInstanceOf(ProjectionFailedException.class);
				continue;
			}

			JVS fused = JVS.read(json);
			JVS fusedTarget = new JVS();
			ProjectionResult r = ProjectionRunner.runFused(List.of("enrich", "index"), type(), fused,
					PlanOutputs.create().editSource(fused).target(fusedTarget), TagSelection.ALL);
			assertThat(r.kinds()).containsExactly("enrich", "index");
			assertThat(fused.getJsonNode()).isEqualTo(seq.getJsonNode());
			assertThat(fusedTarget.getJsonNode()).isEqualTo(seqTarget.getJsonNode());
			compared++;
		}
		assertThat(compared).as("documents that indexed cleanly and were compared").isGreaterThan(10);
	}

	@Test
	@DisplayName("validate + index in one walk equals two walks, and the source is untouched")
	void validatePlusIndex() {
		int compared = 0;
		for (String json : corpus(50)) {
			ViolationCollector seqV = new ViolationCollector();
			JVS seqTarget = new JVS();
			ProjectionRunner.run("validate", type(), JVS.read(json), PlanOutputs.create().violations(seqV), TagSelection.ALL);
			try {
				ProjectionRunner.run("index", type(), JVS.read(json), PlanOutputs.create().target(seqTarget), TagSelection.ALL);
			} catch (ProjectionFailedException e) {
				assertThatThrownBy(() -> ProjectionRunner.runFused(List.of("validate", "index"), type(), JVS.read(json),
						PlanOutputs.create().violations(new ViolationCollector()).target(new JVS()), TagSelection.ALL))
						.isInstanceOf(ProjectionFailedException.class);
				continue;
			}

			JVS fused = JVS.read(json);
			ViolationCollector fusedV = new ViolationCollector();
			JVS fusedTarget = new JVS();
			ProjectionRunner.runFused(List.of("validate", "index"), type(), fused,
					PlanOutputs.create().violations(fusedV).target(fusedTarget), TagSelection.ALL);
			assertThat(fusedV.violations()).isEqualTo(seqV.violations());
			assertThat(fusedTarget.getJsonNode()).isEqualTo(seqTarget.getJsonNode());
			assertThat(fused.getJsonNode()).isEqualTo(JVS.read(json).getJsonNode());
			compared++;
		}
		assertThat(compared).as("documents that indexed cleanly and were compared").isGreaterThan(10);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static PlanKind counting(String name, String group, List<String> log, Set<PlanKind.Output> req, TagSelection tags) {
		return new PlanKind(name, (Predicate<BaseT>) (Predicate) new GroupNameFilter(group),
				(f, g, p) -> (pc, path, m, l) -> log.add(name + "@" + path), ErrorPolicy.SKIP, WalkOrder.DECLARATION, tags, req);
	}

	private static final Type TWO = typeOf("""
			{"name": "fused_two", "fields": [
			  {"name": "a", "type": "core_string", "groups": [{"name": "k2"}, {"name": "k1"}]},
			  {"name": "b", "type": "core_string", "groups": [{"name": "k1"}]}]}""");

	@Test
	@DisplayName("each node is visited once and kinds run in request order, whatever the group order")
	void oneVisitInRequestOrder() {
		List<String> log = new ArrayList<>();
		PlanKind k1 = counting("k1", "k1", log, Set.of(), TagSelection.ALL);
		PlanKind k2 = counting("k2", "k2", log, Set.of(), TagSelection.ALL);
		ProjectionRunner.runKinds(List.of(k1, k2), TWO, JVS.read("{\"a\":\"x\",\"b\":\"y\"}"), PlanOutputs.create(), null);
		assertThat(log).containsExactly("k1@a", "k2@a", "k1@b");
		log.clear();
		ProjectionRunner.runKinds(List.of(k2, k1), TWO, JVS.read("{\"a\":\"x\",\"b\":\"y\"}"), PlanOutputs.create(), null);
		assertThat(log).containsExactly("k2@a", "k1@a", "k1@b");
		assertThat(ProjectionRunner.planFor(List.of(k1, k2), TWO, TagSelection.ALL))
				.isSameAs(ProjectionRunner.planFor(List.of(k1, k2), TWO, TagSelection.ALL));
	}

	@Test
	@DisplayName("a mixed tag selection is rejected unless the caller passes one")
	void mixedSelectionRejected() {
		List<String> log = new ArrayList<>();
		PlanKind k1 = counting("k1", "k1", log, Set.of(), TagSelection.ALL);
		PlanKind k2 = counting("k2", "k2", log, Set.of(), TagSelection.basic());
		assertThatThrownBy(() -> ProjectionRunner.runKinds(List.of(k1, k2), TWO, JVS.read("{}"), PlanOutputs.create(), null))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tag selection");
		ProjectionRunner.runKinds(List.of(k1, k2), TWO, JVS.read("{}"), PlanOutputs.create(), TagSelection.ALL);
	}

	@Test
	@DisplayName("kinds with different walk orders cannot share a walk")
	void mixedWalkOrderRejected() {
		PlanKind legacyOrder = new PlanKind("lo", counting("x", "k1", new ArrayList<>(), Set.of(), TagSelection.ALL).groupSelector(),
				(f, g, p) -> (pc, path, m, l) -> { }, ErrorPolicy.SKIP, WalkOrder.LEGACY, TagSelection.ALL, Set.of());
		PlanKind decl = counting("k2", "k2", new ArrayList<>(), Set.of(), TagSelection.ALL);
		assertThatThrownBy(() -> ProjectionRunner.runKinds(List.of(legacyOrder, decl), TWO, JVS.read("{}"), PlanOutputs.create(), TagSelection.ALL))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("walk orders");
	}
}
