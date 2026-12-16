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
package com.hitorro.jsontypesystem.projections.plan.actions;

import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.projections.EmbeddingProvider;
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.json.JsonValues;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Vectorize: embeds the text at the path and writes {@code <path>_vector} to the target. A null
 * vector, a wrong dimension or a provider exception skips the field and is recorded in the result.
 */
public final class VectorizePlanAction implements PlanAction {

    public static PlanAction create(Field field, Group group, Propaccess path) {
        return new VectorizePlanAction();
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        String text = extractText(pc.read(path), lang);
        if (text == null || text.isEmpty()) {
            return;
        }
        EmbeddingProvider provider = pc.outputs().embeddingProvider();
        float[] vector = provider.embed(text);
        if (vector == null) {
            throw new IllegalStateException("embedding provider returned no vector");
        }
        int expected = provider.dimensions();
        if (vector.length != expected) {
            throw new IllegalStateException("provider returned a vector of length " + vector.length
                    + ", expected " + expected);
        }
        ArrayNode arr = JsonNodeFactory.instance.arrayNode(vector.length);
        for (float f : vector) {
            arr.add(f);
        }
        pc.writer().set(path.toString() + "_vector", arr);
    }

    static String extractText(JsonNode val, String lang) {
        if (val == null || val.isNull()) {
            return null;
        }
        if (val.isString()) {
            return JsonValues.textValue(val);
        }
        if (val.isObject()) {
            JsonNode mls = val.get("mls");
            if (mls != null && mls.isArray() && !mls.isEmpty()) {
                return I18nPlanAction.pickText(mls, lang);
            }
        }
        return null;
    }
}
