/*
 * Copyright (c) 2006-2025 Chris Collins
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

import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises {@code JVS.cachedPropaccess}'s string-path cache. Under the default LEGACY
 * {@link Propaccess.Strategy}, every call returns a fresh defensive copy; under OPTIMIZED it
 * hands back the cached instance directly. This suite must pass unmodified under either setting
 * (run once per {@code -Dhitorro.propaccess.strategy} value to get the A/B signal) — it does not
 * select a strategy itself, since {@link Propaccess.Strategy} is resolved once per JVM.
 */
@DisplayName("JVS Propaccess cache")
class JVSPropaccessCacheTest {

    @Test
    @DisplayName("Repeated string-path calls on the same literal path across JVS instances stay correct and non-aliased")
    void repeatedStringPathCallsStayCorrectUnderOptimizedStrategy() throws PropaccessError {
        String path = "doc.mls[0].text";
        for (int i = 0; i < 1000; i++) {
            JVS a = JVS.read("{\"doc\": {\"mls\": [{\"text\": \"placeholder\"}]}}");
            JVS b = JVS.read("{\"doc\": {\"mls\": [{\"text\": \"placeholder\"}]}}");

            String aValue = "a-" + i;
            String bValue = "b-" + i;

            // Interleaved: both JVS instances resolve the identical literal path string, which
            // means they share the same cached Propaccess entry (and, under OPTIMIZED, the same
            // Propaccess object instance, not just the same cache key).
            a.set(path, aValue);
            b.set(path, bValue);

            assertThat(a.getString(path)).as("iteration %d / a", i).isEqualTo(aValue);
            assertThat(b.getString(path)).as("iteration %d / b", i).isEqualTo(bValue);
        }
    }

    @Test
    @DisplayName("The cached Propaccess for a path string is never observed mutated by other calls")
    void cachedInstanceIsNeverObservedMutated() throws PropaccessError {
        String path = "a.b.c";
        Propaccess before = JVS.cachedPropaccess(path);
        int originalLength = before.length();
        String originalPath = before.getPath();

        JVS jvs = JVS.read("{\"a\": {\"b\": {\"c\": \"v0\"}}}");
        assertThat(jvs.getString(path)).isEqualTo("v0");

        for (int i = 0; i < 50; i++) {
            jvs.set("a.b.c", "v" + i);
            jvs.get("x.y.z[2]");
            jvs.exists("a.b.c");
            jvs.getSize("a.b.c");
        }

        assertThat(jvs.getString(path)).isEqualTo("v49");

        Propaccess after = JVS.cachedPropaccess(path);
        assertThat(after.length()).isEqualTo(originalLength);
        assertThat(after.getPath()).isEqualTo(originalPath);
    }
}
