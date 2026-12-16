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


/** On success PLAN redacts every path as legacy does; on failure legacy is half-redacted and PLAN is not. */
@DisplayName("Redact atomicity: legacy half-redacts on failure, PLAN does not")
class RedactPlanAtomicityTest {

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	/** Ten mask fields and one hmac field: with no key, the hmac field throws part way through the walk. */
	private static Type mixedType() {
		StringBuilder sb = new StringBuilder("{\"name\":\"redact_atomic\",\"fields\":[");
		for (int i = 0; i < 10; i++) {
			sb.append("{\"name\":\"m").append(i).append("\",\"type\":\"core_string\",\"groups\":[{\"name\":\"redact\",\"method\":\"mask\"}]},");
		}
		sb.append("{\"name\":\"h\",\"type\":\"core_string\",\"groups\":[{\"name\":\"redact\",\"method\":\"hmac\"}]}]}");
		return typeOf(sb.toString());
	}

	private static JVS doc() {
		var o = JsonNodeFactory.instance.objectNode();
		for (int i = 0; i < 10; i++) {
			o.put("m" + i, "raw-" + i);
		}
		o.put("h", "raw-h");
		return new JVS(o);
	}

	private static long rawCount(JVS d) {
		return d.getJsonNode().properties().stream().filter(e -> e.getValue().asString().startsWith("raw-")).count();
	}

	@Test
	void legacyLeavesMixedStatePlanDoesNot() {
		Type t = mixedType();
		JVS legacyDoc = doc();
		assertThatThrownBy(() -> legacy(redact(), t, legacyDoc, pc -> { }))
				.isInstanceOf(RedactionFailedException.class);
		long raw = rawCount(legacyDoc);
		assertThat(raw).as("legacy leaves some values raw...").isGreaterThan(0);
		assertThat(raw).as("...while having redacted others").isLessThan(11);

		JVS planDoc = doc();
		assertThatThrownBy(() -> ProjectionRunner.run("redact", t, planDoc, PlanOutputs.create().editSource(planDoc), TagSelection.ALL))
				.isInstanceOf(RedactionFailedException.class);
		assertThat(rawCount(planDoc)).isZero();
		planDoc.getJsonNode().properties().forEach(e -> assertThat(e.getValue().asString()).isEqualTo("***"));
	}

	@Test
	void successRedactsExactlyAsLegacy() {
		Type t = mixedType();
		var key = RedactPlanDifferentialTest.key();
		JVS l = doc();
		legacy(redact(), t, l, pc -> pc.redactionKey = key);
		JVS p = doc();
		ProjectionRunner.run("redact", t, p, PlanOutputs.create().editSource(p).redactionKey(key), TagSelection.ALL);
		assertThat(p.getJsonNode()).isEqualTo(l.getJsonNode());
	}
}
