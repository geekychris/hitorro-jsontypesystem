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
 * HITORRO-4: today, each projection kind handles a per-field failure differently — log and
 * continue, {@code printStackTrace}, an uncaught NPE, aborting the whole walk, returning null for
 * the document, or failing closed (see {@code RedactAction.RedactionFailedException}, the only
 * kind that already fails closed on purpose). A {@link ProjectionKindRegistry} registration picks
 * one of these per kind instead of leaving it to whatever the action class happened to do.
 */
public enum ErrorPolicy {
    /** Propagate the exception; the whole projection fails. */
    FAIL,
    /** Record the field/error in {@link ProjectionResult} and continue projecting other fields. */
    SKIP,
    /** Like {@link #SKIP} for bookkeeping, but the field's value must NOT be written to any
     *  output — used by redact, where a failure to redact must never fall through to exposing the
     *  original value. */
    FAIL_CLOSED
}
