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
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.executors.EnrichExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.FingerprintExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.I18nExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.MaterializeExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.jsontypesystem.executors.RedactExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.RemoveExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ValidateExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.VectorizeExecutionBuilderMapper;
import com.hitorro.jsontypesystem.projections.InMemoryDocumentStore;
import com.hitorro.util.core.iterator.mappers.BaseMapper;
import com.hitorro.util.json.String2JsonMapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Shared fixtures for the HITORRO-72 differential tests: one type that carries a group for every
 * kind, a deterministic corpus generator (a seed per document, so jqwik properties are repeatable),
 * and a way to run any kind through its legacy plan.
 */
final class PlanTestSupport {

	private PlanTestSupport() {
	}

	private static final String2JsonMapper JSON = new String2JsonMapper();

	static final String TYPE_JSON = """
			{"name": "plan_all_kinds", "fields": [
			  {"name": "title", "type": "core_string", "minLength": 3, "maxLength": 12, "groups": [
			     {"name": "index", "method": "identifier"}, {"name": "fingerprint"}, {"name": "validate"}]},
			  {"name": "count", "type": "core_long", "minimum": 10, "maximum": 1000, "groups": [
			     {"name": "index", "method": "long"}, {"name": "fingerprint"}, {"name": "validate"}]},
			  {"name": "body", "type": "core_mls", "groups": [
			     {"name": "i18n"}, {"name": "vectorize"}, {"name": "fingerprint"}, {"name": "enrich"},
			     {"name": "index", "method": "text"}]},
			  {"name": "summary", "type": "core_mls", "groups": [{"name": "i18n"}, {"name": "vectorize"}]},
			  {"name": "tags", "type": "core_string", "vector": true, "groups": [
			     {"name": "index", "method": "identifier"}, {"name": "fingerprint"}]},
			  {"name": "owner", "type": "core_string", "groups": [{"name": "redact", "method": "mask"}]},
			  {"name": "ssn", "type": "core_string", "groups": [{"name": "redact", "method": "hash"}]},
			  {"name": "pw", "type": "core_string", "groups": [{"name": "redact", "method": "hmac"}]},
			  {"name": "nick", "type": "core_string", "groups": [{"name": "redact", "method": "null"}]},
			  {"name": "odd", "type": "core_string", "groups": [{"name": "redact", "method": "scramble"}]},
			  {"name": "ref", "type": "core_string", "groups": [{"name": "materialize"}]},
			  {"name": "refs", "type": "core_string", "vector": true, "groups": [{"name": "materialize"}]},
			  {"name": "scratch", "type": "core_string", "groups": [{"name": "enrich", "tags": ["basic"]}]},
			  {"name": "tagged", "type": "core_string", "groups": [{"name": "enrich", "tags": ["special"]}]},
			  {"name": "plain", "type": "core_string", "groups": [{"name": "enrich"}]}
			]}""";

	private static Type type;

	static synchronized Type type() {
		if (type == null) {
			type = typeOf(TYPE_JSON);
		}
		return type;
	}

	static Type typeOf(String json) {
		Type t = new Type();
		t.init(JSON.apply(json));
		return t;
	}

	static final String DEMO_FULL = """
			{"title": "annual", "count": 42,
			 "body": {"mls": [{"lang": "en", "text": "The quick brown fox."}, {"lang": "fr", "text": "Le renard brun."}]},
			 "summary": {"mls": [{"lang": "de", "text": "Kurz"}]},
			 "tags": ["quarterly", "report"], "owner": "chris", "ssn": "000-00-0000", "pw": "changeme", "nick": "cc",
			 "odd": "whatever", "ref": "doc:1", "refs": ["doc:1", "doc:2", "nope"],
			 "scratch": "s", "tagged": "t", "plain": "p"}""";

	static final String DEMO_SPARSE = """
			{"title": "ab", "count": 5000, "body": "not an envelope", "tags": [], "owner": null,
			 "ref": {"domain": "doc", "did": "2"}}""";

	static final String DEMO_EMPTY = "{}";

	static final List<String> DEMO_DOCS = List.of(DEMO_FULL, DEMO_SPARSE, DEMO_EMPTY);

	/** Demo documents plus {@code n} generated ones. */
	static List<String> corpus(int n) {
		List<String> all = new java.util.ArrayList<>(DEMO_DOCS);
		for (int i = 0; i < n; i++) {
			all.add(generate(1000L + i));
		}
		return all;
	}

	/** Deterministic pseudo-random document: generated strings, MLS envelopes (some malformed), refs, nulls, vectors. */
	static String generate(long seed) {
		Random r = new Random(seed);
		ObjectNode o = JsonNodeFactory.instance.objectNode();
		maybe(r, o, "title", () -> str(r, 0, 20));
		maybe(r, o, "count", () -> JsonNodeFactory.instance.numberNode((long) r.nextInt(2000) - 100));
		for (String k : List.of("body", "summary")) {
			maybe(r, o, k, () -> mls(r));
		}
		maybe(r, o, "tags", () -> {
			ArrayNode a = JsonNodeFactory.instance.arrayNode();
			int n = r.nextInt(5);
			for (int i = 0; i < n; i++) {
				a.add(str(r, 0, 10));
			}
			return a;
		});
		for (String k : List.of("owner", "ssn", "pw", "nick", "odd", "scratch", "tagged", "plain")) {
			maybe(r, o, k, () -> str(r, 0, 15));
		}
		maybe(r, o, "ref", () -> ref(r));
		maybe(r, o, "refs", () -> {
			ArrayNode a = JsonNodeFactory.instance.arrayNode();
			int n = r.nextInt(4);
			for (int i = 0; i < n; i++) {
				a.add(ref(r));
			}
			return a;
		});
		return o.toString();
	}

	private static void maybe(Random r, ObjectNode o, String key, Supplier<JsonNode> v) {
		int roll = r.nextInt(10);
		if (roll < 7) {
			o.set(key, v.get());
		} else if (roll == 7) {
			o.putNull(key);
		}
	}

	private static JsonNode str(Random r, int min, int max) {
		int n = min + r.nextInt(max - min + 1);
		String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789 -";
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < n; i++) {
			sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
		}
		return JsonNodeFactory.instance.stringNode(sb.toString());
	}

	private static JsonNode mls(Random r) {
		if (r.nextInt(8) == 0) {
			return str(r, 1, 10);
		}
		ObjectNode env = JsonNodeFactory.instance.objectNode();
		ArrayNode a = JsonNodeFactory.instance.arrayNode();
		int n = r.nextInt(4);
		String[] langs = {"en", "fr", "de", "EN"};
		for (int i = 0; i < n; i++) {
			ObjectNode e = JsonNodeFactory.instance.objectNode();
			int bad = r.nextInt(8);
			if (bad != 0) {
				e.put("lang", langs[r.nextInt(langs.length)]);
			}
			if (bad != 1) {
				e.set("text", str(r, 0, 25));
			}
			a.add(bad == 2 ? JsonNodeFactory.instance.stringNode("junk") : e);
		}
		env.set("mls", a);
		return env;
	}

	private static JsonNode ref(Random r) {
		return switch (r.nextInt(5)) {
			case 0 -> JsonNodeFactory.instance.stringNode("doc:1");
			case 1 -> JsonNodeFactory.instance.stringNode("doc:2");
			case 2 -> JsonNodeFactory.instance.stringNode("unknown-" + r.nextInt(5));
			case 3 -> {
				ObjectNode o = JsonNodeFactory.instance.objectNode();
				o.put("domain", "doc");
				o.put("did", String.valueOf(1 + r.nextInt(2)));
				yield o;
			}
			default -> JsonNodeFactory.instance.numberNode(r.nextInt(100));
		};
	}

	static InMemoryDocumentStore store() {
		ObjectNode one = JsonNodeFactory.instance.objectNode();
		one.put("title", "first");
		one.putArray("nested").add("x").add(1);
		ObjectNode two = JsonNodeFactory.instance.objectNode();
		two.put("title", "second");
		return new InMemoryDocumentStore().put("doc:1", one).put("doc:2", two);
	}

	/** Runs {@code mapper}'s legacy plan for {@code type} against {@code source}. */
	@SuppressWarnings({"rawtypes", "unchecked"})
	static ProjectionContext legacy(BaseMapper<Type, ExecutionBuilder> mapper, Type type, JVS source,
									Consumer<ProjectionContext> wire) {
		ExecutionBuilder plan = mapper.apply(type);
		plan.finalizeNode();
		ProjectionContext pc = new ProjectionContext();
		pc.source = source;
		pc.target = new JVS();
		wire.accept(pc);
		plan.getExecutor().project(pc);
		return pc;
	}

	static ProjectionContext legacy(BaseMapper<Type, ExecutionBuilder> mapper, JVS source) {
		return legacy(mapper, type(), source, pc -> { });
	}

	static BaseMapper<Type, ExecutionBuilder> enrich() { return new EnrichExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> remove() { return new RemoveExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> redact() { return new RedactExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> validate() { return new ValidateExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> fingerprint() { return new FingerprintExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> materialize() { return new MaterializeExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> i18n() { return new I18nExecutionBuilderMapper(); }
	static BaseMapper<Type, ExecutionBuilder> vectorize() { return new VectorizeExecutionBuilderMapper(); }
}
