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
import com.hitorro.jsontypesystem.testsupport.EngineFlag;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.json.String2JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;

/**
 * HITORRO-4 benchmark harness, run with {@code mvn test -Pbench} (the profile limits surefire to
 * {@code *Benchmark.java}; the default build does not run it). It is a hand-written
 * warm-up-then-time loop, not JMH: no forking, no per-iteration statistics, and the JIT state
 * carries over between measurements in one JVM. Treat differences of a few tenths of a microsecond
 * as noise.
 *
 * <p>Each comparison is timed legacy, then PLAN, then legacy again, so an ordering or warm-up effect
 * shows up as a gap between the two legacy numbers. Every iteration projects a fresh
 * {@link JVS#read} of the same small document. Numbers are printed, not asserted; see
 * {@code docs/projection-engine-report.md} for recorded runs.</p>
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

	private EngineFlag engineFlag;

	@BeforeEach
	void setUp() {
		engineFlag = EngineFlag.save();
		HtTestConfig.assumeCoreTypes();
	}

	@AfterEach
	void restoreEngineFlag() {
		engineFlag.restore();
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

		HtTestConfig.assumeIndexConfig();
		EngineFlag.useLegacy();
		ExecutionBuilder<IndexerAction> legacyPlan = new IndexExecutionBuilderMapper().apply(t);
		DocProjector legacy = fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			legacyPlan.getExecutor().project(pc);
		};
		EngineFlag.usePlan();
		ExecutionBuilder<IndexerAction> planPlan = new IndexExecutionBuilderMapper().apply(buildType("""
				{"name": "bench_index_plan", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "index", "method": "identifier"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "index", "method": "text"}]}
				]}"""));
		DocProjector plan = fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			planPlan.getExecutor().project(pc);
		};
		double legacyMicros = timeMicrosPerOp("index (legacy IndexerAction)", legacy);
		double planMicros = timeMicrosPerOp("index (PLAN PlanIndexerAction)", plan);
		double legacyAgain = timeMicrosPerOp("index (legacy IndexerAction, again)", legacy);
		System.out.printf("[bench] index legacy=%.2fus plan=%.2fus legacy-again=%.2fus%n",
				legacyMicros, planMicros, legacyAgain);
	}

	@Test
	@DisplayName("Fingerprint: legacy HashMap-order walk vs PLAN declaration-order walk")
	void fingerprintLegacyVsPlan() throws Exception {
		Type t = buildType("""
				{"name": "bench_fp", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "fingerprint"}]}
				]}""");

		EngineFlag.useLegacy();
		ExecutionBuilder<FingerprintAction> legacyPlan = fingerprintPlan(t, false);
		// The PLAN walk only applies to a mapper that opts in (supportsPlanEngine); no production
		// fingerprint mapper does yet, so this uses an opted-in copy, as PlanEngineDeclarationOrderTest does.
		EngineFlag.usePlan();
		ExecutionBuilder<FingerprintAction> planPlan = fingerprintPlan(buildType("""
				{"name": "bench_fp_plan", "fields": [
				  {"name": "title",   "type": "core_string", "groups": [{"name": "fingerprint"}]},
				  {"name": "content", "type": "core_mls",    "groups": [{"name": "fingerprint"}]}
				]}"""), true);
		DocProjector legacy = fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			pc.fingerprint = MessageDigest.getInstance("SHA-256");
			legacyPlan.getExecutor().project(pc);
		};
		DocProjector plan = fresh -> {
			ProjectionContext pc = new ProjectionContext();
			pc.source = fresh;
			pc.target = new JVS();
			pc.fingerprint = MessageDigest.getInstance("SHA-256");
			planPlan.getExecutor().project(pc);
		};
		double legacyMicros = timeMicrosPerOp("fingerprint (legacy walk)", legacy);
		double planMicros = timeMicrosPerOp("fingerprint (PLAN walk)", plan);
		double legacyAgain = timeMicrosPerOp("fingerprint (legacy walk, again)", legacy);
		System.out.printf("[bench] fingerprint legacy=%.2fus plan=%.2fus legacy-again=%.2fus%n",
				legacyMicros, planMicros, legacyAgain);
	}

	private static ExecutionBuilder<FingerprintAction> fingerprintPlan(Type t, boolean planEngine) {
		com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper<FingerprintAction> mapper =
				new com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper<>() {
					{
						predicate = (java.util.function.Predicate<com.hitorro.jsontypesystem.BaseT>)
								com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter.fingerprintFilter;
					}

					@Override
					protected boolean supportsPlanEngine() {
						return planEngine;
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
