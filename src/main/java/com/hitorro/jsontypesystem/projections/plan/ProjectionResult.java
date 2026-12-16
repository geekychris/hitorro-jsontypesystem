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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-document outcome of a PLAN projection: the kinds that ran, which fields were skipped or
 * failed and why, and an overall {@link Status}. {@link #errors()} lists everything recorded
 * (skips and failures); {@link #skipped()} the skipped fields with their kind.
 */
public final class ProjectionResult {

    public enum Status {
        /** Every field projected cleanly. */
        OK,
        /** Some fields were skipped (the kind's policy was SKIP); the rest projected. */
        PARTIAL,
        /** A FAIL / FAIL_CLOSED kind failed. */
        FAILED
    }

    /** One field/error pairing recorded under a non-{@code FAIL} {@link ErrorPolicy}. */
    public record FieldError(String path, String message) {
    }

    /** A field a SKIP kind left out. */
    public record Skipped(String kind, String path, String message) {
    }

    private final List<FieldError> errors = new ArrayList<>();
    private final List<Skipped> skipped = new ArrayList<>();
    private final Set<String> kinds = new LinkedHashSet<>();
    private boolean failed;

    public void record(String path, String message) {
        errors.add(new FieldError(path, message));
    }

    public void skip(String kind, String path, String message) {
        skipped.add(new Skipped(kind, path, message));
        errors.add(new FieldError(path, kind + ": " + message));
    }

    public void fail(String kind, String path, String message) {
        failed = true;
        errors.add(new FieldError(path, kind + ": " + message));
    }

    void kind(String name) {
        kinds.add(name);
    }

    public List<FieldError> errors() {
        return Collections.unmodifiableList(errors);
    }

    public List<Skipped> skipped() {
        return Collections.unmodifiableList(skipped);
    }

    /** Kinds that ran, in request order. */
    public Set<String> kinds() {
        return Collections.unmodifiableSet(kinds);
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    public Status status() {
        if (failed) {
            return Status.FAILED;
        }
        return errors.isEmpty() ? Status.OK : Status.PARTIAL;
    }
}
