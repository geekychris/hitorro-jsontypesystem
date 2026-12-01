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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes index fields into a target {@link JVS}, matching {@code IndexerAction}'s field-name/
 * first-value/promote-to-array-on-repeat shape exactly — except values are
 * {@link JsonNode#deepCopy() deep-copied} before being stored, instead of
 * {@code IndexerAction}'s {@code on.set(field, val)}, which stores the source's own node instance
 * by reference. That's the one documented PLAN-vs-legacy difference for the index kind: under
 * PLAN, mutating the source document after projection no longer changes the already-projected
 * target (today it can, for any array/object-valued field, since both sides point at the same
 * node).
 */
public final class JvsIndexSink implements IndexSink {

    private final JVS target;

    public JvsIndexSink(JVS target) {
        this.target = target;
    }

    @Override
    public void emit(String fieldName, JsonNode value, String lang, boolean isMulti) {
        if (value == null || value.isNull()) {
            return;
        }
        JsonNode copy = value.deepCopy();
        ObjectNode on = (ObjectNode) target.getJsonNode();
        JsonNode existing = on.get(fieldName);
        if (existing == null) {
            on.set(fieldName, copy);
        } else {
            ArrayNode arr;
            if (existing.isArray()) {
                arr = (ArrayNode) existing;
            } else {
                arr = JsonNodeFactory.instance.arrayNode();
                arr.add(existing);
                on.set(fieldName, arr);
            }
            arr.add(copy);
        }
    }
}
