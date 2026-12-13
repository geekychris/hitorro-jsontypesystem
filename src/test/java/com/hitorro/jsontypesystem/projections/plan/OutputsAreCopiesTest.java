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

/** Everything a PLAN run writes to an output is a copy: later changes to the source or the store do not reach it. */
@DisplayName("Outputs are copies, never references to source nodes")
class OutputsAreCopiesTest {

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	@Test
	@DisplayName("i18n target")
	void i18n() {
		JVS source = JVS.read(DEMO_FULL);
		JVS target = new JVS();
		ProjectionRunner.run("i18n", type(), source, PlanOutputs.create().target(target), TagSelection.ALL);
		String before = target.getJsonNode().toString();
		source.set("body.mls[0].text", "CHANGED");
		assertThat(target.getJsonNode().toString()).isEqualTo(before);
	}

	@Test
	@DisplayName("materialize target is a copy of the store's document")
	void materialize() {
		var store = store();
		JVS source = JVS.read(DEMO_FULL);
		JVS target = new JVS();
		ProjectionRunner.run("materialize", type(), source, PlanOutputs.create().target(target).documentStore(store), TagSelection.ALL);
		JsonNode written = target.getJsonNode().get("ref");
		assertThat(written).isNotSameAs(store.getDocument("doc:1")).isEqualTo(store.getDocument("doc:1"));
		((tools.jackson.databind.node.ObjectNode) store.getDocument("doc:1")).put("title", "CHANGED");
		assertThat(target.getJsonNode().get("ref").get("title").asString()).isEqualTo("first");
	}

	@Test
	@DisplayName("vectorize target")
	void vectorize() {
		JVS source = JVS.read(DEMO_FULL);
		JVS target = new JVS();
		ProjectionRunner.run("vectorize", type(), source,
				PlanOutputs.create().target(target).embeddingProvider(new HashingEmbeddingProvider(4)), TagSelection.ALL);
		String before = target.getJsonNode().toString();
		source.set("body.mls[0].text", "CHANGED");
		assertThat(target.getJsonNode().toString()).isEqualTo(before);
	}

	@Test
	@DisplayName("source editor writes copy the value")
	void editorCopies() {
		JVS doc = JVS.read("{\"a\":1}");
		var node = JsonNodeFactory.instance.objectNode().put("k", "v");
		new JvsSourceEditor(doc).set("b", node);
		node.put("k", "CHANGED");
		assertThat(doc.getJsonNode().get("b").get("k").asString()).isEqualTo("v");
	}

	@Test
	@DisplayName("index sink and target writer copy")
	void sinksCopy() {
		JVS target = new JVS();
		var node = JsonNodeFactory.instance.objectNode().put("k", "v");
		new JvsIndexSink(target).emit("f", node, null, false);
		new JvsTargetWriter(target).set("g", node);
		node.put("k", "CHANGED");
		assertThat(target.getJsonNode().get("f").get("k").asString()).isEqualTo("v");
		assertThat(target.getJsonNode().get("g").get("k").asString()).isEqualTo("v");
	}

	@Test
	@DisplayName("enrich with an editor does not alias the source into other outputs")
	void enrichInPlace() {
		JVS source = JVS.read(DEMO_FULL);
		ProjectionRunner.run("enrich", type(), source, PlanOutputs.create().editSource(source), TagSelection.ALL);
		assertThat(source.getJsonNode()).isEqualTo(JVS.read(DEMO_FULL).getJsonNode());
	}
}
