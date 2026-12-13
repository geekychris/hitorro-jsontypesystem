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
import com.hitorro.jsontypesystem.FieldConstraints;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.JVSValidator;
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;
import tools.jackson.databind.JsonNode;

/** Validate: checks the field's constraints; an unreadable path becomes an ERROR violation. */
public final class ValidatePlanAction implements PlanAction {

    private final JsonNode fieldMeta;

    private ValidatePlanAction(JsonNode fieldMeta) {
        this.fieldMeta = fieldMeta;
    }

    public static PlanAction create(Field field, Group group, Propaccess path) {
        return new ValidatePlanAction(field == null ? null : field.getMetaNode());
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        if (fieldMeta == null) {
            return;
        }
        String where = path.toString();
        try {
            FieldConstraints.check(where, pc.read(path), fieldMeta, pc.violationCollector().sink());
        } catch (PropaccessError e) {
            pc.violationCollector().add(where, "path access failed during validation: " + e.getMessage(),
                    JVSValidator.Level.ERROR);
        }
    }
}
