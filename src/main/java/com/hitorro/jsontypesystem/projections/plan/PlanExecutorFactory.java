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

import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.ExecutorAction;
import com.hitorro.jsontypesystem.executors.ExecutorFactory;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.util.json.keys.propaccess.Propaccess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The one {@link ExecutorFactory} of the PLAN path: it adapts any list of {@link PlanKind}s to the
 * {@link ExecutionBuilder} tree. Each tree node gets one {@link CompositeAction} holding the
 * actions of every selected kind at that path, ordered by kind order in the request (so
 * enrich-before-index holds), then group declaration order. The composite applies each kind's
 * {@link ErrorPolicy}. One instance builds one plan.
 */
public final class PlanExecutorFactory implements ExecutorFactory<ExecutorAction> {

    private static final ExecutorAction NOOP = (pc, path, isMulti, lang) -> { };

    private final List<PlanKind> kinds;
    private final Map<String, CompositeAction> byPath = new HashMap<>();

    public PlanExecutorFactory(List<PlanKind> kinds) {
        this.kinds = List.copyOf(kinds);
    }

    @Override
    public ExecutorAction getNew(Field field, Group group, Propaccess path) {
        String key = path.getPath();
        CompositeAction composite = byPath.get(key);
        boolean isNew = composite == null;
        if (isNew) {
            composite = new CompositeAction();
            byPath.put(key, composite);
        }
        for (int i = 0; i < kinds.size(); i++) {
            PlanKind kind = kinds.get(i);
            if (kind.groupSelector().test(group)) {
                composite.add(i, kind, kind.actionFactory().create(field, group, path));
            }
        }
        return isNew ? composite : NOOP;
    }

    /** All kinds' actions at one node, run in kind order. */
    static final class CompositeAction implements ExecutorAction<ExecutionBuilder> {

        private record Entry(int order, PlanKind kind, PlanAction action) {
        }

        private final List<Entry> entries = new ArrayList<>();
        private Entry[] frozen;

        void add(int order, PlanKind kind, PlanAction action) {
            int at = entries.size();
            while (at > 0 && entries.get(at - 1).order > order) {
                at--;
            }
            entries.add(at, new Entry(order, kind, action));
            frozen = null;
        }

        @Override
        public void project(ProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
            PlanProjectionContext ctx = (PlanProjectionContext) pc;
            Entry[] es = frozen;
            if (es == null) {
                es = entries.toArray(new Entry[0]);
                frozen = es;
            }
            for (Entry e : es) {
                try {
                    e.action.apply(ctx, path, isMulti, lang);
                } catch (Exception ex) {
                    handle(ctx, e.kind, path, ex);
                }
            }
        }

        private static void handle(PlanProjectionContext ctx, PlanKind kind, Propaccess path, Exception ex) {
            String where = path.toString();
            switch (kind.errorPolicy()) {
                case SKIP -> ctx.result().skip(kind.name(), where, String.valueOf(ex.getMessage() != null ? ex.getMessage() : ex));
                case FAIL_CLOSED -> ctx.markFailClosed(kind.name(), where, ex);
                case FAIL -> {
                    ctx.result().fail(kind.name(), where, String.valueOf(ex.getMessage() != null ? ex.getMessage() : ex));
                    throw new ProjectionFailedException(kind.name() + " failed at " + where, ex, ctx.result());
                }
            }
        }
    }
}
