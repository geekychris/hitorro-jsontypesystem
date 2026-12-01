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
package com.hitorro.jsontypesystem.bench;

import com.hitorro.jsontypesystem.JVS;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.EnrichExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.FingerprintAction;
import com.hitorro.jsontypesystem.executors.FingerprintFactory;
import com.hitorro.jsontypesystem.executors.IndexExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.IndexerAction;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;

/**
 * HITORRO-4 benchmark harness — a plain class (not matched by surefire's default
 * {@code **}{@code /*Test.java} include pattern), run deliberately via {@code mvn test -Pbench},
 * which overrides surefire's includes to this class only. Hand-rolled warm-up-then-time, not JMH
 * (lower build-script risk, no new annotation-processing plugin), per the agreed plan.
 *
 * <p>Each kind is measured on a fresh {@link JVS#read} per iteration (not a shared/reused
 * document), matching the ticket's "fresh deep copies" measurement methodology. Numbers are
 * printed, not asserted — hardware in whatever environment runs this varies; see
 * {@code docs/projection-engine-report.md} for the numbers this produced (or, if no JDK/Maven
 * toolchain was available, a note that it was never run).</p>
 */
@DisplayName("Projection engine benchmark (run via mvn test -Pbench)")
class ProjectionBenchmark {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();
	private static final int WARMUP = 2_000;
	private static final int ITERATIONS = 20_000;

	private static Type buildType(String json) {
		Type t = new Type();
		t.init(jsonMapper.apply(json));
		return t;
	}

	@AfterEach
	void clearFlag() {
		System.clearProperty(ProjectionEngine.PROPERTY);
	}

	private interface DocProjector {
		void project(JVS fresh) throws Exception;
	}

	private static double timeMicrosPerOp(String label, DocProjector projector) throws Exception {
		String payload = """
				{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"The quick brown fox jumps over the lazy dog."}]}}""";
		for (int i = 0; i < WARMUP; i++) {
			projector.project(JVS.read(payload));
		}
		long start = System.nanoTime();
		for (int i = 0; i < ITERATIONS; i++) {
			projector.project(JVS.read(payload));
		}
		long elapsedNanos = System.nanoTime() - start;
		double microsPerOp = elapsedNanos / 1000.0 / ITERATIONS;
		System.out.printf("[bench] %-40s %10.2f us/op  (%d iterations)%n", label, microsPerOp, ITERATIONS);
		return microsPerOp;
	}

	@Test
	@DisplayName("Enrich: a no-op touch, baseline walk cost")
	void enrichBaseline() throws Exception {
		Type t = buildType("""
				{"name": "bench_enrich", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "enrich"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "enrich"}]}
				]}""");
		ExecutionBuilder plan = new EnrichExecutionBuilderMapper().apply(t);
		plan.finalizeNode();
		timeMicrosPerOp("enrich (legacy walk)", fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			plan.getExecutor().project(pc);
		});
	}

	@Test
	@DisplayName("Index: legacy IndexerAction vs PLAN PlanIndexerAction")
	void indexLegacyVsPlan() throws Exception {
		Type t = buildType("""
				{"name": "bench_index", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "index", "method": "text"}]}
				]}""");

		ExecutionBuilder<IndexerAction> legacyPlan;
		try {
			legacyPlan = new IndexExecutionBuilderMapper().apply(t);
			legacyPlan.finalizeNode();
		} catch (IllegalStateException notConfigured) {
			System.out.println("[bench] skipping index benchmark: solr_fields.json did not resolve ("
					+ notConfigured.getMessage() + ")");
			return;
		}
		double legacyMicros = timeMicrosPerOp("index (legacy IndexerAction)", fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			legacyPlan.getExecutor().project(pc);
		});

		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		ExecutionBuilder<IndexerAction> planPlan = new IndexExecutionBuilderMapper().apply(buildType("""
				{"name": "bench_index_plan", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "index", "method": "text"}]}
				]}"""));
		planPlan.finalizeNode();
		double planMicros = timeMicrosPerOp("index (PLAN PlanIndexerAction)", fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			planPlan.getExecutor().project(pc);
		});

		System.out.printf("[bench] index legacy=%.2fus plan=%.2fus delta=%.2fus%n",
				legacyMicros, planMicros, planMicros - legacyMicros);
	}

	@Test
	@DisplayName("Fingerprint: legacy HashMap-order walk vs PLAN declaration-order walk")
	void fingerprintLegacyVsPlan() throws Exception {
		Type t = buildType("""
				{"name": "bench_fp", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "fingerprint"}]}
				]}""");

		ExecutionBuilder<FingerprintAction> legacyPlan = fingerprintPlan(t);
		timeMicrosPerOp("fingerprint (legacy walk)", fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			pc.fingerprint = MessageDigest.getInstance("SHA-256");
			legacyPlan.getExecutor().project(pc);
		});

		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
		ExecutionBuilder<FingerprintAction> planPlan = fingerprintPlan(buildType("""
				{"name": "bench_fp_plan", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "fingerprint"}]}
				]}"""));
		timeMicrosPerOp("fingerprint (PLAN walk)", fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			pc.fingerprint = MessageDigest.getInstance("SHA-256");
			planPlan.getExecutor().project(pc);
		});
	}

	private static ExecutionBuilder<FingerprintAction> fingerprintPlan(Type t) {
		com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper<FingerprintAction> mapper =
				new com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper<>() {
					{
						predicate = (java.util.function.Predicate<com.hitorro.jsontypesystem.BaseT>)
								com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter.fingerprintFilter;
					}

					@Override
					public ExecutionBuilder<FingerprintAction> getFactory() {
						return new ExecutionBuilder<>(new FingerprintFactory());
					}
				};
		ExecutionBuilder<FingerprintAction> plan = mapper.apply(t);
		plan.finalizeNode();
		return plan;
	}
}
