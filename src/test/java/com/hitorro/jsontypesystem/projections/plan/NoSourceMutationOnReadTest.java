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
import com.hitorro.jsontypesystem.executors.IndexExecutionBuilderMapper;

/**
 * PLAN without a source editor leaves the caller's document byte-identical. Legacy index is shown
 * to change it: reading a typed document's dynamic {@code id} stores the computed value.
 */
@DisplayName("No source mutation as a side effect of reads")
class NoSourceMutationOnReadTest {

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

	private static JVS typed(Type t) {
		JVS d = new JVS();
		d.setType(t);
		d.set("oid.domain", "dd");
		d.set("oid.did", "11");
		return d;
	}

	@Test
	@DisplayName("index: legacy stores the computed id in the source; PLAN leaves the source alone and indexes the same value")
	void indexTyped() {
		HtTestConfig.assumeIndexConfig();
		Type t = typeOf("{\"name\":\"nomut_index\",\"fields\":[{\"name\":\"oid\",\"type\":\"core_id\"}]}");
		EngineFlag.useLegacy();
		JVS legacySource = typed(t);
		String before = legacySource.getJsonNode().toString();
		var pc = legacy(new IndexExecutionBuilderMapper(), t, legacySource, c -> { });
		assertThat(legacySource.getJsonNode().toString()).as("legacy mutates").isNotEqualTo(before);

		JVS planSource = typed(t);
		JVS target = new JVS();
		ProjectionRunner.run("index", t, planSource, PlanOutputs.create().target(target), TagSelection.ALL);
		assertThat(planSource.getJsonNode().toString()).as("PLAN does not").isEqualTo(before);
		assertThat(target.getJsonNode()).isEqualTo(pc.target.getJsonNode());
		assertThat(target.getJsonNode().toString()).contains("dd:11");
	}

	@Test
	@DisplayName("validate, fingerprint, i18n, vectorize, materialize and enrich as a reader leave every document untouched")
	void readersLeaveSourceAlone() {
		for (String json : corpus(20)) {
			for (boolean typedDoc : new boolean[] {false, true}) {
				for (String kind : List.of("validate", "fingerprint", "i18n", "vectorize", "materialize", "enrich")) {
					if (typedDoc && kind.equals("enrich")) {
						// Typed enrich walks core_mlselem's dynamic NLP fields; with the fixture's language data
						// that recurses forever in IsoLanguage.getPennAndTreebank (legacy too), so it is not exercised.
						continue;
					}
					JVS doc = JVS.read(json);
					if (typedDoc) {
						doc.setType(type());
					}
					String before = doc.getJsonNode().toString();
					ProjectionRunner.run(kind, type(), doc, PlanOutputs.create().target(new JVS())
							.violations(new ViolationCollector()).fingerprint(new FingerprintCollector())
							.embeddingProvider(new HashingEmbeddingProvider(4)).documentStore(store()), TagSelection.ALL);
					assertThat(doc.getJsonNode().toString()).as(kind + " typed=" + typedDoc).isEqualTo(before);
				}
			}
		}
	}

	@Test
	@DisplayName("a reader snapshot keeps the document's type, so computed values are the same as in place")
	void snapshotKeepsType() {
		HtTestConfig.assumeIndexConfig();
		Type t = typeOf("{\"name\":\"nomut_index2\",\"fields\":[{\"name\":\"oid\",\"type\":\"core_id\"}]}");
		JVS inPlace = typed(t);
		JVS targetInPlace = new JVS();
		ProjectionRunner.run("index", t, inPlace, PlanOutputs.create().target(targetInPlace).editSource(inPlace), TagSelection.ALL);
		JVS snapshotted = typed(t);
		JVS targetSnap = new JVS();
		ProjectionRunner.run("index", t, snapshotted, PlanOutputs.create().target(targetSnap), TagSelection.ALL);
		assertThat(targetSnap.getJsonNode()).isEqualTo(targetInPlace.getJsonNode());
		assertThat(inPlace.getJsonNode().toString()).as("with an editor the change is permitted and kept").contains("dd:11");
	}
}
