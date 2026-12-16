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
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Context of one PLAN walk. A subclass, so {@link ProjectionContext} gains nothing. It owns the
 * walk's {@link ValueCache} and exposes the run's explicit outputs.
 *
 * <p>{@code source} (inherited, read by the walker too) is the caller's document only when the run
 * has a {@link SourceEditor}; otherwise it is a private snapshot, so reads (which in this type
 * system can create intermediate nodes and compute dynamic fields) never change the caller's JVS.</p>
 */
public final class PlanProjectionContext extends ProjectionContext {

    private final PlanOutputs outputs;
    private final ValueCache cache = new ValueCache();
    private final Map<Class<?>, Object> state = new HashMap<>();
    private final List<String> failClosed = new ArrayList<>();

    PlanProjectionContext(JVS original, PlanOutputs outputs) {
        this.outputs = outputs;
        this.source = outputs.editor() != null ? outputs.editor().document() : snapshot(original);
        this.target = new JVS();
        this.documentStore = outputs.documentStore();
        this.embeddingProvider = outputs.embeddingProvider();
        this.redactionKey = outputs.redactionKey();
    }

    /** A private copy that keeps the original's type (a type not in the registry would not survive {@code clone()}). */
    private static JVS snapshot(JVS original) {
        JVS copy = original.clone();
        if (original.getType() != null && copy.getType() == null) {
            copy.setType(original.getType());
        }
        return copy;
    }

    /** The value at {@code path}, read from the document at most once per walk. Do not mutate it. */
    public JsonNode read(Propaccess path) {
        return cache.read(source, path);
    }

    /** Enrich's read: lets dynamic fields compute and keeps the result in the edited document. */
    public JsonNode touch(Propaccess path) {
        SourceEditor e = outputs.editor();
        if (e == null) {
            return read(path);
        }
        cache.invalidate(path.toString());
        JsonNode v = e.touch(path);
        cache.invalidate(path.toString());
        return v;
    }

    /** Writes through the editor and invalidates the cached path. */
    public void editSet(String path, JsonNode value) {
        requireEditor().set(path, value);
        cache.invalidate(path);
    }

    public void editRemove(String path) {
        requireEditor().remove(path);
        cache.invalidate(path);
    }

    private SourceEditor requireEditor() {
        if (outputs.editor() == null) {
            throw new IllegalStateException("this projection changes the source and needs PlanOutputs.editSource(...)");
        }
        return outputs.editor();
    }

    public PlanOutputs outputs() {
        return outputs;
    }

    public TargetWriter writer() {
        return outputs.targetWriter();
    }

    public IndexSink indexSink() {
        return outputs.indexSink();
    }

    public SourceEditor editor() {
        return outputs.editor();
    }

    public ViolationCollector violationCollector() {
        return outputs.violations();
    }

    public FingerprintCollector fingerprintCollector() {
        return outputs.fingerprint();
    }

    public ProjectionResult result() {
        return outputs.result();
    }

    public ValueCache cache() {
        return cache;
    }

    /** Per-walk scratch state for a kind (redact keeps its queue here). */
    @SuppressWarnings("unchecked")
    public <T> T state(Class<T> type, Supplier<T> init) {
        return (T) state.computeIfAbsent(type, k -> init.get());
    }

    @SuppressWarnings("unchecked")
    public <T> T stateOrNull(Class<T> type) {
        return (T) state.get(type);
    }

    void markFailClosed(String kind, String path, Throwable cause) {
        failClosed.add(kind);
        outputs.result().fail(kind, path, String.valueOf(cause));
    }

    /** Whether a FAIL_CLOSED kind recorded a failure in this walk. */
    public boolean failedClosed(String kind) {
        return failClosed.contains(kind);
    }
}
