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
 * HITORRO-4: the single switch between today's projection machinery and the new compiled,
 * declaration-ordered one. Every caller-visible behavior stays on the legacy path unless this
 * system property is set — flipping it on only changes: (a) field/group walk order (declaration
 * order instead of {@code HashMap} order — see {@code Type.visitDeclarationOrder}), (b) whether a
 * given kind's compiled plan is shared via a single cache keyed by name (already true
 * unconditionally since the {@code Type.getExecBuilderCache} quick win — this flag doesn't change
 * that), and (c) for the "index" kind specifically, writing through {@link IndexSink} with copied
 * values instead of {@code IndexerAction}'s direct source-node references (see
 * {@link PlanIndexerAction}).
 */
public final class ProjectionEngine {

    public static final String PROPERTY = "hitorro.projection.engine";
    public static final String PLAN_VALUE = "PLAN";

    private ProjectionEngine() {
    }

    public static boolean isPlanEngine() {
        return PLAN_VALUE.equalsIgnoreCase(System.getProperty(PROPERTY));
    }
}
