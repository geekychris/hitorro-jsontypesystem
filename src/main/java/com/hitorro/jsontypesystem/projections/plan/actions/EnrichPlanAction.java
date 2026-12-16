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
import com.hitorro.util.json.keys.propaccess.Propaccess;

/**
 * Enrich: read the path so dynamic fields compute. With a {@code SourceEditor} the computed value
 * is kept in the edited document (legacy behaviour, now an explicit permission); without one the
 * computation happens on the run's snapshot and the caller's document is untouched.
 */
public final class EnrichPlanAction implements PlanAction {

    public static PlanAction create(Field field, Group group, Propaccess path) {
        return new EnrichPlanAction();
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        pc.touch(path);
    }
}
