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

/** PLAN's digest is a function of the document and the declared field order, never of HashMap layout or the JVM. */
@DisplayName("Fingerprint PLAN determinism")
class FingerprintPlanDeterminismTest {

	private static String typeJson(String... names) {
		StringBuilder sb = new StringBuilder("{\"name\":\"fp_det\",\"fields\":[");
		for (int i = 0; i < names.length; i++) {
			sb.append(i > 0 ? "," : "").append("{\"name\":\"").append(names[i])
					.append("\",\"type\":\"core_string\",\"groups\":[{\"name\":\"fingerprint\"}]}");
		}
		return sb.append("]}").toString();
	}

	private static final String DOC = "{\"alpha\":\"1\",\"bravo\":\"2\",\"charlie\":null,\"delta\":\"4\",\"Aa\":\"x\",\"BB\":\"y\"}";

	static String digest(String... names) {
		FingerprintCollector fc = new FingerprintCollector();
		ProjectionRunner.run("fingerprint", typeOf(typeJson(names)), JVS.read(DOC), PlanOutputs.create().fingerprint(fc), TagSelection.ALL);
		return fc.hex();
	}

	/** Entry point of the forked JVM below. */
	public static void main(String[] args) {
		System.out.println("DIGEST=" + digest("alpha", "bravo", "charlie", "delta", "Aa", "BB"));
	}

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	@Test
	@DisplayName("identical across repeated runs")
	void repeatable() {
		assertThat(digest("alpha", "bravo", "charlie", "delta", "Aa", "BB"))
				.isEqualTo(digest("alpha", "bravo", "charlie", "delta", "Aa", "BB"));
	}

	@Test
	@DisplayName("changes when two fields are re-declared in a different order")
	void declarationOrderMatters() {
		assertThat(digest("alpha", "bravo", "charlie", "delta", "Aa", "BB"))
				.isNotEqualTo(digest("bravo", "alpha", "charlie", "delta", "Aa", "BB"));
		// the hash-colliding names follow declaration order too, which legacy HashMap order cannot do
		assertThat(digest("Aa", "BB", "alpha")).isNotEqualTo(digest("BB", "Aa", "alpha"));
	}

	@Test
	@DisplayName("adding an unrelated field to the schema leaves the relative feed order of the others alone")
	void unrelatedFieldDoesNotReorder() {
		FingerprintCollector withExtra = new FingerprintCollector();
		FingerprintCollector without = new FingerprintCollector();
		for (String n : new String[] {"alpha", "bravo", "delta"}) {
			JVS d = JVS.read(DOC);
			without.add(n, d.get(n));
			withExtra.add(n, d.get(n));
		}
		assertThat(digest("alpha", "bravo", "delta")).isEqualTo(without.hex());
	}

	@Test
	@DisplayName("identical in a fresh JVM")
	void freshJvm() throws Exception {
		String javaBin = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
		ProcessBuilder pb = new ProcessBuilder(javaBin, "-Dhitorro.test.noFixture=true",
				"-DHT_BIN=" + System.getProperty("HT_BIN"), "-DHT_DATA=" + System.getProperty("HT_DATA", ""),
				"-cp", System.getProperty("java.class.path"), FingerprintPlanDeterminismTest.class.getName());
		pb.redirectErrorStream(true);
		Process p = pb.start();
		String out = new String(p.getInputStream().readAllBytes());
		assertThat(p.waitFor()).as(out).isZero();
		String line = out.lines().filter(l -> l.startsWith("DIGEST=")).findFirst().orElseThrow(() -> new AssertionError(out));
		assertThat(line.substring("DIGEST=".length())).isEqualTo(digest("alpha", "bravo", "charlie", "delta", "Aa", "BB"));
	}
}
