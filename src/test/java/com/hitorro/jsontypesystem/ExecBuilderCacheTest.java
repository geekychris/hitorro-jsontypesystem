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
package com.hitorro.jsontypesystem;

import com.hitorro.jsontypesystem.executors.EnrichExecutionBuilderMapper;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.util.core.events.cache.HashCache;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-4 quick win: {@link Type#getExecBuilderCache} used to construct a brand-new
 * {@link HashCache} on every call. Any caller that builds a fresh mapper per request (rather than
 * holding a long-lived reference) therefore rebuilt its whole compiled plan from scratch every
 * time — the "plans rebuilt per call" complaint. It must now return the same cache instance for
 * the same name across independent calls, regardless of which mapper instance is passed.
 */
@DisplayName("Type.getExecBuilderCache shares one cache per name")
class ExecBuilderCacheTest {

	@Test
	@DisplayName("Two calls with the same name, different mapper instances, return the same cache")
	void sameNameSameCacheAcrossCalls() {
		String name = "exec-builder-cache-test-" + System.identityHashCode(new Object());

		HashCache<Type, ExecutionBuilder> first = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> second = Type.getExecBuilderCache(name, new EnrichExecutionBuilderMapper());

		assertThat(second).isSameAs(first);
	}

	@Test
	@DisplayName("Different names get different caches")
	void differentNamesDifferentCaches() {
		String base = "exec-builder-cache-test-distinct-" + System.identityHashCode(new Object());

		HashCache<Type, ExecutionBuilder> a = Type.getExecBuilderCache(base + "-a", new EnrichExecutionBuilderMapper());
		HashCache<Type, ExecutionBuilder> b = Type.getExecBuilderCache(base + "-b", new EnrichExecutionBuilderMapper());

		assertThat(a).isNotSameAs(b);
	}
}
