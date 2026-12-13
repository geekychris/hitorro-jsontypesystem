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
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.json.JsonValues;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;

/**
 * Materialize: resolves a reference through the document store and writes the full document to the
 * target at the same path (legacy replaced the reference in the source). An unresolvable
 * reference writes nothing, so the source reference stays the only record of it.
 */
public final class MaterializePlanAction implements PlanAction {

    private static final String CORE_ID_SEPARATOR = ":";

    public static PlanAction create(Field field, Group group, Propaccess path) {
        return new MaterializePlanAction();
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        JsonNode val = pc.read(path);
        if (val == null || val.isNull()) {
            return;
        }
        String id = extractId(val);
        if (id == null) {
            return;
        }
        JsonNode resolved = pc.outputs().documentStore().getDocument(id);
        if (resolved != null) {
            pc.writer().set(path, resolved);
        }
    }

    static String extractId(JsonNode ref) {
        if (ref == null || ref.isNull()) {
            return null;
        }
        if (ref.isString()) {
            return JsonValues.textValue(ref);
        }
        if (!ref.isObject()) {
            return null;
        }
        JsonNode id = ref.get("id");
        if (id != null) {
            if (id.isString() && !JsonValues.textValue(id).isEmpty()) {
                return JsonValues.textValue(id);
            }
            if (id.isNumber()) {
                return JsonValues.asText(id);
            }
        }
        JsonNode domain = ref.get("domain");
        JsonNode did = ref.get("did");
        if (domain != null && domain.isString() && did != null && did.isString()) {
            return JsonValues.textValue(domain) + CORE_ID_SEPARATOR + JsonValues.textValue(did);
        }
        return null;
    }
}
