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
package com.hitorro.jsontypesystem.executors;

import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.testsupport.HtTestConfig;
import com.hitorro.util.json.String2JsonMapper;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.hitorro.jsontypesystem.BaseT;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-72 step 0 (gate, written before any fingerprint code): is today's fingerprint feed order
 * the declaration order? {@code FingerprintOrderingTest} only shows that <em>re-declaring</em> the
 * same field set in another JSON order leaves the digest unchanged. That does not make the order
 * "nondeterministic": {@code String.hashCode} is stable across JVMs, so {@code HashMap} order is a
 * pure function of the field-name set. This test proves what the order is a function <em>of</em>:
 * the legacy order is not the declaration order, it moves when an unrelated field is added, and for
 * names whose hashes collide it follows insertion order. So a digest depends on the schema's field
 * <em>set</em>, never on the order the schema author chose, and PLAN's declaration order is a
 * documented, deliberate difference (see the report).
 */
@DisplayName("Fingerprint order proof: legacy order is a HashMap function of the field-name set, "
		+ "not declaration order; it shifts when an unrelated field is added")
class FingerprintOrderProofTest {

	private static final String2JsonMapper jsonMapper = new String2JsonMapper();

	@BeforeEach
	void requireCoreTypes() {
		HtTestConfig.assumeCoreTypes();
	}

	private static Type typeOf(List<String> names) {
		String fields = names.stream()
				.map(n -> "{\"name\":\"" + n + "\",\"type\":\"core_string\",\"groups\":[{\"name\":\"fingerprint\"}]}")
				.collect(Collectors.joining(","));
		Type t = new Type();
		t.init(jsonMapper.apply("{\"name\":\"fp_proof\",\"fields\":[" + fields + "]}"));
		return t;
	}

	/** Field names in the order the legacy walk creates their fingerprint actions. */
	static List<String> legacyOrder(List<String> declared) {
		List<String> seen = new ArrayList<>();
		ExecutorFactory<ExecutorAction> rec = (Field f, Group g, Propaccess p) -> {
			seen.add(p.getPath());
			return (pc, path, isMulti, lang) -> { };
		};
		ExecutionBuilder<ExecutorAction> b = new ExecutionBuilder<>(rec);
		typeOf(declared).visit(b, (Predicate<BaseT>) GroupNameFilter.fingerprintFilter, new Propaccess(""));
		return seen;
	}

	private static final List<String> NAMES = List.of("alpha", "bravo", "charlie", "delta", "echo", "foxtrot",
			"golf", "hotel", "india", "juliet", "kilo", "lima");

	@Test
	@DisplayName("legacy order differs from declaration order")
	void legacyIsNotDeclarationOrder() {
		List<String> legacy = legacyOrder(NAMES);
		assertThat(legacy).containsExactlyInAnyOrderElementsOf(NAMES);
		assertThat(legacy).isNotEqualTo(NAMES);
	}

	@Test
	@DisplayName("adding an unrelated field changes the relative order of two existing fields")
	void addingFieldReordersExistingPair() {
		List<String> base = legacyOrder(NAMES);
		boolean shifted = false;
		for (int extra = 0; extra < 200 && !shifted; extra++) {
			List<String> more = new ArrayList<>(NAMES);
			more.add("extra" + extra);
			List<String> after = legacyOrder(more);
			after.remove("extra" + extra);
			shifted = !after.equals(base);
		}
		assertThat(shifted).as("some added field moves existing fields relative to each other").isTrue();
	}

	@Test
	@DisplayName("names with equal hash codes (Aa/BB) are ordered by insertion order")
	void collidingHashesFollowInsertion() {
		assertThat("Aa".hashCode()).isEqualTo("BB".hashCode());
		List<String> ab = legacyOrder(List.of("Aa", "BB"));
		List<String> ba = legacyOrder(List.of("BB", "Aa"));
		assertThat(ab).isEqualTo(List.of("Aa", "BB"));
		assertThat(ba).isEqualTo(List.of("BB", "Aa"));
	}

	@Test
	@DisplayName("legacy order is repeatable within a JVM (a function of the name set)")
	void legacyOrderIsRepeatable() {
		assertThat(legacyOrder(NAMES)).isEqualTo(legacyOrder(NAMES));
	}
}
