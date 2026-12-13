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
import com.hitorro.jsontypesystem.executors.BaseProjectionFactoryMapper;
import com.hitorro.jsontypesystem.executors.ExecutorFactory;
import com.hitorro.jsontypesystem.executors.ProjectionContext;

/** Every kind registered once on the PLAN engine, with no per-kind factory or mapper class. */
@DisplayName("ProjectionKindRegistry: PLAN kinds")
class ProjectionKindRegistryPlanTest {

	private static final List<String> KINDS = List.of("index", "enrich", "remove", "redact", "validate", "fingerprint",
			"materialize", "i18n", "vectorize");

	@Test
	@DisplayName("all nine kinds have a PlanKind with a policy, order and default tags")
	void allKindsRegistered() {
		assertThat(ProjectionKindRegistry.planKindNames()).containsAll(KINDS);
		for (String k : KINDS) {
			PlanKind pk = ProjectionKindRegistry.planKind(k);
			assertThat(pk.name()).isEqualTo(k);
			assertThat(pk.errorPolicy()).isNotNull();
			assertThat(pk.defaultTags()).isNotNull();
			assertThat(pk.walkOrder()).isEqualTo(WalkOrder.DECLARATION);
		}
		assertThat(ProjectionKindRegistry.planKind("redact").errorPolicy()).isEqualTo(ErrorPolicy.FAIL_CLOSED);
		assertThat(ProjectionKindRegistry.planKind("fingerprint").errorPolicy()).isEqualTo(ErrorPolicy.FAIL);
		assertThat(ProjectionKindRegistry.get("fingerprint").errorPolicy()).isEqualTo(ErrorPolicy.FAIL);
	}

	@Test
	@DisplayName("a compiled plan's factory is PlanExecutorFactory")
	void compiledWithOneFactory() throws Exception {
		HtTestConfig.assumeCoreTypes();
		for (String k : KINDS) {
			var plan = ProjectionRunner.planFor(List.of(ProjectionKindRegistry.planKind(k)), type(), TagSelection.ALL);
			var f = com.hitorro.jsontypesystem.executors.ExecutionBuilder.class.getDeclaredField("factory");
			f.setAccessible(true);
			assertThat(f.get(plan)).as(k).isInstanceOf(PlanExecutorFactory.class);
		}
	}

	@Test
	@DisplayName("no BaseProjectionFactoryMapper subclass and no ExecutorFactory but PlanExecutorFactory / PlanIndexerFactory under projections.plan")
	void noPerKindClasses() throws Exception {
		var url = ProjectionKindRegistry.class.getProtectionDomain().getCodeSource().getLocation();
		java.nio.file.Path root = java.nio.file.Path.of(url.toURI()).resolve("com/hitorro/jsontypesystem/projections/plan");
		List<Class<?>> classes = new ArrayList<>();
		try (var s = java.nio.file.Files.walk(root)) {
			for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) s.filter(x -> x.toString().endsWith(".class"))::iterator) {
				String rel = java.nio.file.Path.of(url.toURI()).relativize(p).toString();
				classes.add(Class.forName(rel.substring(0, rel.length() - 6).replace('/', '.')));
			}
		}
		assertThat(classes.size()).isGreaterThan(20);
		for (Class<?> c : classes) {
			if (c.getSimpleName().equals("RegistryDrivenMapper")) {
				continue; // HITORRO-4's one generic registry adapter for Type.projectionCache, not a per-kind class
			}
			assertThat(BaseProjectionFactoryMapper.class.isAssignableFrom(c)).as(c.getName()).isFalse();
			if (ExecutorFactory.class.isAssignableFrom(c)) {
				assertThat(c.getSimpleName()).isIn("PlanExecutorFactory", "PlanIndexerFactory");
			}
		}
	}

	@Test
	@DisplayName("ProjectionContext gains no public fields")
	void projectionContextUnchanged() {
		var names = java.util.Arrays.stream(ProjectionContext.class.getDeclaredFields())
				.filter(f -> java.lang.reflect.Modifier.isPublic(f.getModifiers()))
				.map(java.lang.reflect.Field::getName).toList();
		assertThat(names).containsExactlyInAnyOrder("sb", "path", "source", "target", "trace", "violations",
				"fingerprint", "documentStore", "embeddingProvider", "redactionKey");
	}

	@Test
	@DisplayName("Type.java still has no static initializer: kinds register through the registry, not an edit to Type")
	void typeHasNoStaticBlock() throws Exception {
		String src = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/hitorro/jsontypesystem/Type.java"));
		assertThat(src).doesNotContainPattern("static\\s*\\{");
	}

	@Test
	@DisplayName("registerPlan makes a new kind runnable by name")
	void registerPlanByName() {
		HtTestConfig.assumeCoreTypes();
		ProjectionKindRegistry.registerPlan(new PlanKind("test-noop", ProjectionKindRegistry.planKind("enrich").groupSelector(),
				(f, g, p) -> (pc, path, m, l) -> { }, ErrorPolicy.SKIP, WalkOrder.DECLARATION, TagSelection.ALL, Set.of()));
		assertThat(ProjectionRunner.run("test-noop", type(), JVS.read(DEMO_FULL), PlanOutputs.create(), TagSelection.ALL).status())
				.isEqualTo(ProjectionResult.Status.OK);
	}
}
