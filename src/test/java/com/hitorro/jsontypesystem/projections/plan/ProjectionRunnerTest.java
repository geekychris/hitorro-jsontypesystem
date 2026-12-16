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

@DisplayName("ProjectionRunner")
class ProjectionRunnerTest {

	private EngineFlag flag;

	@BeforeEach
	void setUp() {
		flag = EngineFlag.save();
		HtTestConfig.assumeCoreTypes();
	}

	@org.junit.jupiter.api.AfterEach
	void restore() {
		flag.restore();
	}

	@Test
	@DisplayName("run ignores hitorro.projection.engine")
	void ignoresFlag() {
		String[] out = new String[2];
		for (int i = 0; i < 2; i++) {
			if (i == 0) {
				EngineFlag.useLegacy();
			} else {
				EngineFlag.usePlan();
			}
			FingerprintCollector fc = new FingerprintCollector();
			ProjectionRunner.run("fingerprint", type(), JVS.read(DEMO_FULL), PlanOutputs.create().fingerprint(fc), TagSelection.ALL);
			out[i] = fc.hex();
		}
		assertThat(out[0]).isEqualTo(out[1]);
	}

	@Test
	@DisplayName("plans are cached per kinds + tag selection + type and shared across calls")
	void planCache() {
		Type t = typeOf(PlanTestSupport.TYPE_JSON);
		PlanKind enrich = ProjectionKindRegistry.planKind("enrich");
		PlanKind remove = ProjectionKindRegistry.planKind("remove");
		var a = ProjectionRunner.planFor(List.of(enrich), t, TagSelection.ALL);
		assertThat(ProjectionRunner.planFor(List.of(enrich), t, TagSelection.ALL)).isSameAs(a);
		assertThat(ProjectionRunner.planFor(List.of(enrich), t, TagSelection.basic())).isNotSameAs(a);
		assertThat(ProjectionRunner.planFor(List.of(remove), t, TagSelection.ALL)).isNotSameAs(a);
		assertThat(ProjectionRunner.planFor(List.of(enrich), typeOf(PlanTestSupport.TYPE_JSON), TagSelection.ALL)).isNotSameAs(a);
		assertThat(ProjectionRunner.planFor(List.of(enrich, remove), t, TagSelection.ALL)).isNotSameAs(a);
	}

	@Test
	@DisplayName("the result carries kinds, status, skipped and errors")
	void resultPopulated() {
		ProjectionResult ok = ProjectionRunner.run("i18n", type(), JVS.read(DEMO_FULL), PlanOutputs.create().target(new JVS()), TagSelection.ALL);
		assertThat(ok.kinds()).containsExactly("i18n");
		assertThat(ok.status()).isEqualTo(ProjectionResult.Status.OK);
		assertThat(ok.errors()).isEmpty();
		assertThat(ok.hasErrors()).isFalse();
		ProjectionResult partial = ProjectionRunner.run("vectorize", type(), JVS.read(DEMO_FULL),
				PlanOutputs.create().target(new JVS()).embeddingProvider(new com.hitorro.jsontypesystem.projections.EmbeddingProvider() {
					public int dimensions() { return 4; }
					public float[] embed(String t) { return null; }
				}), TagSelection.ALL);
		assertThat(partial.status()).isEqualTo(ProjectionResult.Status.PARTIAL);
		assertThat(partial.skipped()).isNotEmpty();
		assertThat(partial.errors()).hasSameSizeAs(partial.skipped());
	}

	@Test
	@DisplayName("the source's own type is used when none is passed; no type is refused")
	void typeFromSource() {
		JVS doc = JVS.read(DEMO_FULL);
		assertThatThrownBy(() -> ProjectionRunner.run("i18n", doc, PlanOutputs.create().target(new JVS())))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no type");
		doc.setType(type());
		JVS target = new JVS();
		ProjectionRunner.run("i18n", doc, PlanOutputs.create().target(target));
		assertThat(target.getJsonNode().has("body")).isTrue();
	}
}
