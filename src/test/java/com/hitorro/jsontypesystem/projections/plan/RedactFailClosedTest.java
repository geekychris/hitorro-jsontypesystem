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


/**
 * Redact is fail-closed in every mode: whatever fails, and wherever, no selected path is left
 * holding its original value, the run throws {@link RedactionFailedException} and the result is
 * FAILED. Secrets here are generated at run time.
 */
@DisplayName("Redact fail-closed, per mode")
class RedactFailClosedTest {

	private static final List<String> MODES = List.of("mask", "hash", "hmac", "null", "unknown");
	private static final int FIELDS = 5;

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	private static Type typeFor(String mode) {
		String method = mode.equals("unknown") ? "scramble" : mode;
		StringBuilder sb = new StringBuilder("{\"name\":\"redact_fc_" + mode + "\",\"fields\":[");
		for (int i = 0; i < FIELDS; i++) {
			sb.append(i > 0 ? "," : "").append("{\"name\":\"f").append(i).append("\",\"type\":\"core_string\",")
					.append("\"groups\":[{\"name\":\"redact\",\"method\":\"").append(method).append("\"}]}");
		}
		return typeOf(sb.append("]}").toString());
	}

	private static String randomSecret() {
		return java.util.UUID.randomUUID().toString();
	}

	private static JVS docWithSecrets(List<String> secrets) {
		var o = JsonNodeFactory.instance.objectNode();
		for (int i = 0; i < FIELDS; i++) {
			String s = randomSecret();
			secrets.add(s);
			o.put("f" + i, s);
		}
		return new JVS(o);
	}

	private static javax.crypto.SecretKey key() {
		byte[] b = new byte[32];
		new java.security.SecureRandom().nextBytes(b);
		return new javax.crypto.spec.SecretKeySpec(b, "HmacSHA256");
	}

	/** An editor whose n-th write throws, once. */
	private static final class FailingEditor implements SourceEditor {
		private final JvsSourceEditor delegate;
		private final int failOn;
		private int writes;

		FailingEditor(JVS doc, int failOn) {
			this.delegate = new JvsSourceEditor(doc);
			this.failOn = failOn;
		}

		@Override public JVS document() { return delegate.document(); }
		@Override public JsonNode touch(Propaccess path) { return delegate.touch(path); }
		@Override public void set(String path, JsonNode value) {
			if (++writes == failOn) {
				throw new IllegalStateException("forced write failure #" + failOn);
			}
			delegate.set(path, value);
		}
		@Override public void remove(String path) { delegate.remove(path); }
	}

	private static void assertScrubbed(JVS doc, List<String> secrets) {
		for (int i = 0; i < FIELDS; i++) {
			JsonNode v = doc.getJsonNode().get("f" + i);
			assertThat(v).as("f%d present", i).isNotNull();
			boolean masked = v.isString() && v.asString().equals("***");
			assertThat(masked || v.isNull()).as("f%d is '***' or null, was %s", i, v).isTrue();
			assertThat(v.toString()).doesNotContain(secrets.get(i));
		}
	}

	@Test
	@DisplayName("a write failure on the Nth field leaves every selected path scrubbed, in every mode")
	void writeFailureOnNthField() {
		for (String mode : MODES) {
			for (int n = 1; n <= FIELDS; n++) {
				List<String> secrets = new ArrayList<>();
				JVS doc = docWithSecrets(secrets);
				ProjectionResult result = new ProjectionResult();
				PlanOutputs out = PlanOutputs.create().editor(new FailingEditor(doc, n)).redactionKey(key()).result(result);
				assertThatThrownBy(() -> ProjectionRunner.run("redact", typeFor(mode), doc, out, TagSelection.ALL))
						.as("mode %s, failure on write %d", mode, n)
						.isInstanceOf(RedactionFailedException.class);
				assertThat(result.status()).isEqualTo(ProjectionResult.Status.FAILED);
				assertScrubbed(doc, secrets);
				// earlier and later fields end in the same state
				assertThat(doc.getJsonNode().get("f0")).isEqualTo(doc.getJsonNode().get("f" + (FIELDS - 1)));
			}
		}
	}

	@Test
	@DisplayName("hmac without a key fails on the first field and still scrubs every selected path")
	void hmacWithoutKey() {
		List<String> secrets = new ArrayList<>();
		JVS doc = docWithSecrets(secrets);
		ProjectionResult result = new ProjectionResult();
		PlanOutputs out = PlanOutputs.create().editSource(doc).result(result);
		assertThatThrownBy(() -> ProjectionRunner.run("redact", typeFor("hmac"), doc, out, TagSelection.ALL))
				.isInstanceOf(RedactionFailedException.class);
		assertThat(result.status()).isEqualTo(ProjectionResult.Status.FAILED);
		assertScrubbed(doc, secrets);
	}

	@Test
	@DisplayName("a failure while computing (an unreadable path) scrubs the others too")
	void readFailureScrubsEverything() {
		List<String> secrets = new ArrayList<>();
		var o = JsonNodeFactory.instance.objectNode();
		for (int i = 0; i < FIELDS; i++) {
			String s = randomSecret();
			secrets.add(s);
			o.put("f" + i, s);
		}
		JVS doc = new JVS(o) {
			@Override
			public JsonNode get(Propaccess pa) throws PropaccessError {
				if (pa.toString().equals("f2")) {
					throw new PropaccessError("forced read failure");
				}
				return super.get(pa);
			}
		};
		ProjectionResult result = new ProjectionResult();
		assertThatThrownBy(() -> ProjectionRunner.run("redact", typeFor("mask"), doc,
				PlanOutputs.create().editSource(doc).result(result), TagSelection.ALL))
				.isInstanceOf(RedactionFailedException.class);
		assertThat(result.status()).isEqualTo(ProjectionResult.Status.FAILED);
		assertScrubbed(doc, secrets);
	}

	@Test
	@DisplayName("redact without a source editor is refused before anything runs")
	void requiresEditor() {
		JVS doc = new JVS(JsonNodeFactory.instance.objectNode().put("f0", "x"));
		assertThatThrownBy(() -> ProjectionRunner.run("redact", typeFor("mask"), doc, PlanOutputs.create(), TagSelection.ALL))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("EDITOR");
		assertThat(doc.getString("f0")).isEqualTo("x");
	}
}
