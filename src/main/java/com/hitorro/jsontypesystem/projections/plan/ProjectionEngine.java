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

/**
 * HITORRO-4: the switch between today's projection walk and the PLAN engine. Nothing changes unless
 * this system property is set, and then only for kinds whose mapper opts in
 * ({@code BaseProjectionFactoryMapper#supportsPlanEngine()}). For those kinds it changes: (a) the
 * field/group walk order (declaration order instead of {@code HashMap} order, see
 * {@code Type.visitDeclarationOrder}), and (b) for the "index" kind, writing through
 * {@link IndexSink} with copied values instead of {@code IndexerAction}'s references into the
 * source document (see {@link PlanIndexerAction}). The plan is still the same
 * {@code ExecutionBuilder} tree of per-field actions, built once per type and cached by
 * {@code Type.getExecBuilderCache} under either setting; PLAN does not generate code.
 */
public final class ProjectionEngine {

    public static final String PROPERTY = "hitorro.projection.engine";
    public static final String PLAN_VALUE = "PLAN";

    private ProjectionEngine() {
    }

    /** Read on every call, so setting or clearing the property while the JVM runs takes effect on the next projection. */
    public static boolean isPlanEngine() {
        return PLAN_VALUE.equalsIgnoreCase(System.getProperty(PROPERTY));
    }
}
