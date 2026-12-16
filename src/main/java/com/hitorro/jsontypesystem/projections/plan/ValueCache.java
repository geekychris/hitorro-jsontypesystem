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
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Walk-scoped cache of values read from the (view of the) source, keyed by path. Kinds sharing a
 * fused walk read each path from the document once. Cached nodes are the document's own, so
 * readers must not mutate them or hand them out; writers copy. An edit invalidates the path and
 * everything under it. One instance per walk, never shared between threads.
 */
public final class ValueCache {

    private static final JsonNode MISSING = tools.jackson.databind.node.JsonNodeFactory.instance.missingNode();

    private final Map<String, JsonNode> values = new HashMap<>();

    /** The value at {@code path} in {@code doc}, read at most once until invalidated. Null when absent. */
    public JsonNode read(JVS doc, Propaccess path) {
        String key = path.toString();
        JsonNode v = values.get(key);
        if (v == null) {
            v = doc.get(path);
            values.put(key, v == null ? MISSING : v);
            return v;
        }
        return v == MISSING ? null : v;
    }

    public void invalidate(String path) {
        values.remove(path);
        Iterator<String> it = values.keySet().iterator();
        while (it.hasNext()) {
            String k = it.next();
            if (k.length() > path.length() && k.startsWith(path)
                    && (k.charAt(path.length()) == '.' || k.charAt(path.length()) == '[')) {
                it.remove();
            }
        }
    }

    public void clear() {
        values.clear();
    }

    public int size() {
        return values.size();
    }
}
