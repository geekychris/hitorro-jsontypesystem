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

/** Remove: legacy plan vs PLAN editor; remove selects groups named "enrich" (legacy quirk kept). */
@DisplayName("Remove: legacy vs PLAN (differential)")
class RemovePlanDifferentialTest {

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	static void check(String json) {
		JVS l = JVS.read(json);
		legacy(remove(), l);
		JVS p = JVS.read(json);
		ProjectionResult r = ProjectionRunner.run("remove", type(), p, PlanOutputs.create().editSource(p), TagSelection.ALL);
		assertThat(r.status()).isEqualTo(ProjectionResult.Status.OK);
		assertThat(p.getJsonNode()).isEqualTo(l.getJsonNode());
	}

	@Test
	@DisplayName("demo documents")
	void demo() {
		for (String json : DEMO_DOCS) {
			check(json);
		}
		JVS p = JVS.read(DEMO_FULL);
		ProjectionRunner.run("remove", type(), p, PlanOutputs.create().editSource(p), TagSelection.ALL);
		assertThat(p.getJsonNode().has("scratch")).as("the enrich-group field really was removed").isFalse()
				.isEqualTo(p.getJsonNode().has("plain"));
	}

	@Property(tries = 60)
	@AddLifecycleHook(com.hitorro.jsontypesystem.testsupport.RequiresCoreTypes.class)
	void generated(@ForAll long seed) {
		check(generate(seed));
	}

	@Test
	@DisplayName("a tag selection narrows what is removed: basic keeps the 'special' field")
	void tagSelection() {
		JVS p = JVS.read(DEMO_FULL);
		ProjectionRunner.run("remove", type(), p, PlanOutputs.create().editSource(p), TagSelection.basic());
		assertThat(p.getJsonNode().has("scratch")).isFalse();
		assertThat(p.getJsonNode().has("plain")).isFalse();
		assertThat(p.getJsonNode().has("tagged")).isTrue();
	}
}
