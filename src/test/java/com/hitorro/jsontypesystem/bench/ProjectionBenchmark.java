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

	// ---- HITORRO-72: the other eight kinds, legacy vs PLAN, and fused vs separate walks ----------

	private static final String ALL_KINDS_TYPE = """
			{"name": "bench_all", "fields": [
			  {"name": "title",   "type": "core_string", "minLength": 3, "groups": [
			     {"name": "index", "method": "identifier"}, {"name": "fingerprint"}, {"name": "validate"}, {"name": "enrich"}]},
			  {"name": "content", "type": "core_mls", "groups": [
			     {"name": "i18n"}, {"name": "vectorize"}, {"name": "fingerprint"}, {"name": "index", "method": "text"}]},
			  {"name": "secret",  "type": "core_string", "groups": [{"name": "redact", "method": "mask"}]},
			  {"name": "ref",     "type": "core_string", "groups": [{"name": "materialize"}]},
			  {"name": "scratch", "type": "core_string", "groups": [{"name": "enrich"}]}
			]}""";

	private static final String ALL_KINDS_DOC = """
			{"title": "annual-report", "content": {"mls": [{"lang":"en","text":"The quick brown fox jumps over the lazy dog."}]},
			 "secret": "changeme", "ref": "doc:1", "scratch": "x"}""";

	private static double timeDoc(String label, String payload, DocProjector projector) throws Exception {
		for (int i = 0; i < WARMUP; i++) {
			projector.project(JVS.read(payload));
		}
		long start = System.nanoTime();
		for (int i = 0; i < ITERATIONS; i++) {
			projector.project(JVS.read(payload));
		}
		double us = (System.nanoTime() - start) / 1000.0 / ITERATIONS;
		System.out.printf("[bench] %-44s %10.2f us/op%n", label, us);
		return us;
	}

	@Test
	@DisplayName("The eight other kinds: legacy vs PLAN vs legacy again (us/doc)")
	void eightKindsLegacyVsPlan() throws Exception {
		Type t = buildType(ALL_KINDS_TYPE);
		var store = new com.hitorro.jsontypesystem.projections.InMemoryDocumentStore()
				.put("doc:1", jsonMapper.apply("{\"title\": \"first\"}"));
		var provider = new com.hitorro.jsontypesystem.projections.HashingEmbeddingProvider(64);
		var key = new javax.crypto.spec.SecretKeySpec(new byte[32], "HmacSHA256");
		EngineFlag.useLegacy();
		String[] kinds = {"enrich", "remove", "validate", "fingerprint", "i18n", "vectorize", "materialize", "redact"};
		for (String kind : kinds) {
			com.hitorro.util.core.iterator.mappers.BaseMapper<Type, ExecutionBuilder> mapper = switch (kind) {
				case "enrich" -> new EnrichExecutionBuilderMapper();
				case "remove" -> new com.hitorro.jsontypesystem.executors.RemoveExecutionBuilderMapper();
				case "validate" -> new com.hitorro.jsontypesystem.executors.ValidateExecutionBuilderMapper();
				case "fingerprint" -> new com.hitorro.jsontypesystem.executors.FingerprintExecutionBuilderMapper();
				case "i18n" -> new com.hitorro.jsontypesystem.executors.I18nExecutionBuilderMapper();
				case "vectorize" -> new com.hitorro.jsontypesystem.executors.VectorizeExecutionBuilderMapper();
				case "materialize" -> new com.hitorro.jsontypesystem.executors.MaterializeExecutionBuilderMapper();
				default -> new com.hitorro.jsontypesystem.executors.RedactExecutionBuilderMapper();
			};
			ExecutionBuilder legacyPlan = mapper.apply(t);
			legacyPlan.finalizeNode();
			DocProjector legacy = fresh -> {
				ProjectionContext pc = new ProjectionContext();
				pc.source = fresh;
				pc.target = new JVS();
				pc.violations = new java.util.ArrayList<>();
				pc.fingerprint = MessageDigest.getInstance("SHA-256");
				pc.documentStore = store;
				pc.embeddingProvider = provider;
				pc.redactionKey = key;
				legacyPlan.getExecutor().project(pc);
			};
			DocProjector plan = fresh -> {
				com.hitorro.jsontypesystem.projections.plan.PlanOutputs out =
						com.hitorro.jsontypesystem.projections.plan.PlanOutputs.create().target(new JVS())
								.violations(new com.hitorro.jsontypesystem.projections.plan.ViolationCollector())
								.fingerprint(new com.hitorro.jsontypesystem.projections.plan.FingerprintCollector())
								.documentStore(store).embeddingProvider(provider).redactionKey(key);
				if (kind.equals("remove") || kind.equals("redact") || kind.equals("enrich")) {
					out.editSource(fresh);
				}
				com.hitorro.jsontypesystem.projections.plan.ProjectionRunner.run(kind, t, fresh, out,
						com.hitorro.jsontypesystem.projections.plan.TagSelection.ALL);
			};
			double l1 = timeDoc(kind + " (legacy)", ALL_KINDS_DOC, legacy);
			double p = timeDoc(kind + " (PLAN)", ALL_KINDS_DOC, plan);
			double l2 = timeDoc(kind + " (legacy, again)", ALL_KINDS_DOC, legacy);
			System.out.printf("[bench] KIND %-12s legacy=%.2fus plan=%.2fus legacy-again=%.2fus%n", kind, l1, p, l2);
		}
	}

	@Test
	@DisplayName("Fused walk vs separate walks: enrich+index and validate+index (us/doc)")
	void fusedVsSeparate() throws Exception {
		HtTestConfig.assumeIndexConfig();
		Type t = buildType(ALL_KINDS_TYPE);
		for (String other : new String[] {"enrich", "validate"}) {
			DocProjector separate = fresh -> {
				var out1 = com.hitorro.jsontypesystem.projections.plan.PlanOutputs.create()
						.violations(new com.hitorro.jsontypesystem.projections.plan.ViolationCollector());
				if (other.equals("enrich")) {
					out1.editSource(fresh);
				}
				com.hitorro.jsontypesystem.projections.plan.ProjectionRunner.run(other, t, fresh, out1,
						com.hitorro.jsontypesystem.projections.plan.TagSelection.ALL);
				var out2 = com.hitorro.jsontypesystem.projections.plan.PlanOutputs.create().target(new JVS());
				com.hitorro.jsontypesystem.projections.plan.ProjectionRunner.run("index", t, fresh, out2,
						com.hitorro.jsontypesystem.projections.plan.TagSelection.ALL);
			};
			DocProjector fused = fresh -> {
				var out = com.hitorro.jsontypesystem.projections.plan.PlanOutputs.create().target(new JVS())
						.violations(new com.hitorro.jsontypesystem.projections.plan.ViolationCollector());
				if (other.equals("enrich")) {
					out.editSource(fresh);
				}
				com.hitorro.jsontypesystem.projections.plan.ProjectionRunner.runFused(java.util.List.of(other, "index"), t,
						fresh, out, com.hitorro.jsontypesystem.projections.plan.TagSelection.ALL);
			};
			double s1 = timeDoc(other + " + index (two walks)", ALL_KINDS_DOC, separate);
			double f = timeDoc(other + " + index (one fused walk)", ALL_KINDS_DOC, fused);
			double s2 = timeDoc(other + " + index (two walks, again)", ALL_KINDS_DOC, separate);
			System.out.printf("[bench] FUSED %-9s+index separate=%.2fus fused=%.2fus separate-again=%.2fus%n", other, s1, f, s2);
		}
	}
}
