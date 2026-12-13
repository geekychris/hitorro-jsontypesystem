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

/** One error policy per kind: FAIL throws and records, SKIP records and continues; nothing prints a stack trace or NPEs. */
@DisplayName("Error policy")
class ErrorPolicyTest {

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static Predicate<BaseT> named(String n) {
		return (Predicate<BaseT>) (Predicate) new GroupNameFilter(n);
	}

	private static final Type BOOM = typeOf("""
			{"name": "boom_type", "fields": [
			  {"name": "a", "type": "core_string", "groups": [{"name": "boom"}]},
			  {"name": "b", "type": "core_string", "groups": [{"name": "boom"}]},
			  {"name": "c", "type": "core_string", "groups": [{"name": "boom"}]}]}""");

	private static PlanKind boom(ErrorPolicy policy, List<String> visited) {
		return new PlanKind("boom", named("boom"), (f, g, p) -> (pc, path, multi, lang) -> {
			visited.add(path.toString());
			if (path.toString().equals("b")) {
				throw new IllegalStateException("b is broken");
			}
		}, policy, WalkOrder.DECLARATION, TagSelection.ALL, Set.of());
	}

	private static JVS abc() {
		return JVS.read("{\"a\":\"1\",\"b\":\"2\",\"c\":\"3\"}");
	}

	@Test
	@DisplayName("FAIL throws ProjectionFailedException, records it, and stops")
	void failThrows() {
		List<String> visited = new ArrayList<>();
		ProjectionResult result = new ProjectionResult();
		assertThatThrownBy(() -> ProjectionRunner.runKinds(List.of(boom(ErrorPolicy.FAIL, visited)), BOOM, abc(),
				PlanOutputs.create().result(result), TagSelection.ALL))
				.isInstanceOf(ProjectionFailedException.class).hasMessageContaining("boom failed at b");
		assertThat(result.status()).isEqualTo(ProjectionResult.Status.FAILED);
		assertThat(result.errors()).hasSize(1);
		assertThat(visited).containsExactly("a", "b");
	}

	@Test
	@DisplayName("SKIP records the field in result.skipped() and keeps going")
	void skipRecordsAndContinues() {
		List<String> visited = new ArrayList<>();
		ProjectionResult result = ProjectionRunner.runKinds(List.of(boom(ErrorPolicy.SKIP, visited)), BOOM, abc(),
				PlanOutputs.create(), TagSelection.ALL);
		assertThat(visited).containsExactly("a", "b", "c");
		assertThat(result.status()).isEqualTo(ProjectionResult.Status.PARTIAL);
		assertThat(result.skipped()).singleElement().satisfies(s -> {
			assertThat(s.kind()).isEqualTo("boom");
			assertThat(s.path()).isEqualTo("b");
			assertThat(s.message()).contains("b is broken");
		});
	}

	@Test
	@DisplayName("failures print no stack trace and raise no NPE on null/absent values")
	void noPrintStackTraceNoNpe() {
		java.io.PrintStream err = System.err;
		java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
		System.setErr(new java.io.PrintStream(captured));
		try {
			for (String json : List.of("{}", "{\"title\":null,\"count\":null,\"body\":null,\"ref\":null,\"refs\":null}")) {
				ViolationCollector vc = new ViolationCollector();
				ProjectionRunner.run("validate", type(), JVS.read(json), PlanOutputs.create().violations(vc), TagSelection.ALL);
				ProjectionRunner.run("i18n", type(), JVS.read(json), PlanOutputs.create().target(new JVS()), TagSelection.ALL);
				ProjectionRunner.run("vectorize", type(), JVS.read(json),
						PlanOutputs.create().target(new JVS()).embeddingProvider(new HashingEmbeddingProvider(4)), TagSelection.ALL);
				ProjectionRunner.run("materialize", type(), JVS.read(json),
						PlanOutputs.create().target(new JVS()).documentStore(store()), TagSelection.ALL);
				ProjectionRunner.run("fingerprint", type(), JVS.read(json),
						PlanOutputs.create().fingerprint(new FingerprintCollector()), TagSelection.ALL);
			}
			ProjectionRunner.runKinds(List.of(boom(ErrorPolicy.SKIP, new ArrayList<>())), BOOM, abc(), PlanOutputs.create(), TagSelection.ALL);
		} finally {
			System.setErr(err);
		}
		assertThat(captured.toString()).doesNotContain("Exception").doesNotContain("\tat ");
	}

	private static EmbeddingProvider provider(int dims, java.util.function.Function<String, float[]> f) {
		return new EmbeddingProvider() {
			@Override public int dimensions() { return dims; }
			@Override public float[] embed(String text) { return f.apply(text); }
		};
	}

	@Test
	@DisplayName("vectorize: wrong dimension, null vector and provider exception are skipped and recorded")
	void vectorizeSkips() {
		List<EmbeddingProvider> bad = List.of(
				provider(4, t -> new float[3]),
				provider(4, t -> null),
				provider(4, t -> { throw new IllegalStateException("provider down"); }));
		for (EmbeddingProvider p : bad) {
			JVS target = new JVS();
			ProjectionResult r = ProjectionRunner.run("vectorize", type(), JVS.read(DEMO_FULL),
					PlanOutputs.create().target(target).embeddingProvider(p), TagSelection.ALL);
			assertThat(r.status()).isEqualTo(ProjectionResult.Status.PARTIAL);
			assertThat(r.skipped()).extracting(ProjectionResult.Skipped::path).contains("body", "summary");
			assertThat(target.getJsonNode().has("body_vector")).isFalse();
		}
	}

	@Test
	@DisplayName("vectorize on a multi-valued field: legacy throws out of the walk, PLAN records the skip")
	void vectorizeOnVectorField() {
		Type t = typeOf("""
				{"name": "vec_multi", "fields": [
				  {"name": "tags", "type": "core_string", "vector": true, "groups": [{"name": "vectorize"}]},
				  {"name": "one", "type": "core_string", "groups": [{"name": "vectorize"}]}]}""");
		String json = "{\"tags\":[\"x\",\"y\"],\"one\":\"z\"}";
		var provider = new HashingEmbeddingProvider(4);
		assertThatThrownBy(() -> legacy(vectorize(), t, JVS.read(json), pc -> pc.embeddingProvider = provider))
				.isInstanceOf(RuntimeException.class);
		JVS target = new JVS();
		ProjectionResult r = ProjectionRunner.run("vectorize", t, JVS.read(json),
				PlanOutputs.create().target(target).embeddingProvider(provider), TagSelection.ALL);
		assertThat(r.skipped()).extracting(ProjectionResult.Skipped::path).containsExactly("tags[0]", "tags[1]");
		assertThat(target.getJsonNode().has("one_vector")).isTrue();
	}

	/** A document whose read of one path throws. */
	private static JVS faulty(String json, String badPath) {
		return new JVS(JVS.read(json).getJsonNode()) {
			@Override
			public JsonNode get(Propaccess pa) throws PropaccessError {
				if (pa.toString().equals(badPath)) {
					throw new PropaccessError("cannot read " + badPath);
				}
				return super.get(pa);
			}
		};
	}

	@Test
	@DisplayName("validate: an unreadable path becomes an ERROR violation")
	void validatePathErrorBecomesViolation() {
		JVS doc = faulty(DEMO_FULL, "title");
		ViolationCollector vc = new ViolationCollector();
		ProjectionResult r = ProjectionRunner.run("validate", type(), doc,
				PlanOutputs.create().editSource(doc).violations(vc), TagSelection.ALL);
		assertThat(r.status()).isEqualTo(ProjectionResult.Status.OK);
		assertThat(vc.violations()).anySatisfy(v -> {
			assertThat(v.path()).isEqualTo("title");
			assertThat(v.level()).isEqualTo(JVSValidator.Level.ERROR);
			assertThat(v.message()).contains("path access failed");
		});
	}

	@Test
	@DisplayName("fingerprint is FAIL: an unreadable path fails the run instead of hashing a partial document")
	void fingerprintFails() {
		JVS doc = faulty(DEMO_FULL, "count");
		ProjectionResult result = new ProjectionResult();
		assertThatThrownBy(() -> ProjectionRunner.run("fingerprint", type(), doc,
				PlanOutputs.create().editSource(doc).fingerprint(new FingerprintCollector()).result(result), TagSelection.ALL))
				.isInstanceOf(ProjectionFailedException.class);
		assertThat(result.status()).isEqualTo(ProjectionResult.Status.FAILED);
	}

	@Test
	@DisplayName("missing outputs and unknown kinds are refused up front")
	void configurationErrors() {
		JVS doc = JVS.read(DEMO_FULL);
		assertThatThrownBy(() -> ProjectionRunner.run("validate", type(), doc, PlanOutputs.create(), TagSelection.ALL))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("VIOLATIONS");
		assertThatThrownBy(() -> ProjectionRunner.run("remove", type(), doc, PlanOutputs.create(), TagSelection.ALL))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("EDITOR");
		assertThatThrownBy(() -> ProjectionRunner.run("nope", type(), doc, PlanOutputs.create(), TagSelection.ALL))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nope");
	}
}
