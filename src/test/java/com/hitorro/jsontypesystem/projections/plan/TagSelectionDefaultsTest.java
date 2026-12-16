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
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.executors.GroupTagPredicates;

/** One explicit tag-selection rule per caller. */
@DisplayName("Tag selection defaults")
class TagSelectionDefaultsTest {

	private static Group group(List<String> tags) {
		return new Group() {
			@Override public List<String> getTags() { return tags; }
		};
	}

	@Test
	@DisplayName("objretrieval default: basic plus untagged")
	void objretrievalDefaultIsBasicPlusUntagged() {
		var p = TagSelection.objretrievalDefault().predicate();
		assertThat(p.test(group(List.of("basic")))).isTrue();
		assertThat(p.test(group(List.of()))).isTrue();
		assertThat(p.test(group(List.of("special")))).isFalse();
		assertThat(TagSelection.objretrievalDefault().cacheKeySuffix()).isEqualTo(TagSelection.basic().cacheKeySuffix());
	}

	@Test
	@DisplayName("explicit tags: those tags plus untagged")
	void explicitTags() {
		var p = TagSelection.objretrievalDefault("special").predicate();
		assertThat(p.test(group(List.of("special")))).isTrue();
		assertThat(p.test(group(List.of("basic")))).isFalse();
		assertThat(p.test(group(List.of()))).isTrue();
	}

	@Test
	@DisplayName("anyOfOrUntagged(empty) and ALL select every group")
	void emptyMeansEverything() {
		for (var p : List.of(GroupTagPredicates.anyOfOrUntagged(Set.of()), TagSelection.ALL.predicate(),
				TagSelection.anyOfOrUntagged(Set.of()).predicate())) {
			assertThat(p.test(group(List.of("anything")))).isTrue();
			assertThat(p.test(group(List.of()))).isTrue();
		}
	}

	@Test
	@DisplayName("a group with null tags is untagged, with no NPE")
	void nullTags() {
		assertThat(TagSelection.basic().predicate().test(group(null))).isTrue();
		assertThat(TagSelection.anyOf(Set.of("basic")).predicate().test(group(null))).isFalse();
		assertThat(TagSelection.ALL.predicate().test(group(null))).isTrue();
		BaseT notAGroup = new com.hitorro.jsontypesystem.Field();
		assertThat(TagSelection.basic().predicate().test(notAGroup)).isFalse();
	}

	@Test
	@DisplayName("the cache key differs per selection")
	void cacheKeys() {
		var keys = Set.of(TagSelection.ALL.cacheKeySuffix(), TagSelection.basic().cacheKeySuffix(),
				TagSelection.anyOf(Set.of("basic")).cacheKeySuffix(), TagSelection.objretrievalDefault("special").cacheKeySuffix(),
				TagSelection.objretrievalDefault("a", "b").cacheKeySuffix());
		assertThat(keys).hasSize(5);
	}

	@Test
	@DisplayName("a run's selection decides which groups run: basic skips the 'special' enrich group")
	void selectionDrivesTheWalk() {
		HtTestConfig.assumeCoreTypes();
		for (var e : java.util.Map.of(TagSelection.ALL, 3, TagSelection.basic(), 2,
				TagSelection.objretrievalDefault("special"), 2).entrySet()) {
			JVS doc = JVS.read(DEMO_FULL);
			ProjectionRunner.run("remove", type(), doc, PlanOutputs.create().editSource(doc), e.getKey());
			long gone = List.of("scratch", "tagged", "plain").stream().filter(k -> !doc.getJsonNode().has(k)).count();
			assertThat(gone).as(e.getKey().cacheKeySuffix()).isEqualTo((long) e.getValue());
		}
	}
}
