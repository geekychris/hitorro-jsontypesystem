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
import com.hitorro.jsontypesystem.projections.DocumentStore;
import com.hitorro.jsontypesystem.projections.EmbeddingProvider;

import javax.crypto.SecretKey;
import java.util.EnumSet;
import java.util.Set;

/** The explicit outputs (and inputs such as the embedding provider) of one PLAN run. */
public final class PlanOutputs {

    private TargetWriter targetWriter;
    private IndexSink indexSink;
    private SourceEditor editor;
    private ViolationCollector violations;
    private FingerprintCollector fingerprint;
    private DocumentStore documentStore;
    private EmbeddingProvider embeddingProvider;
    private SecretKey redactionKey;
    private ProjectionResult result = new ProjectionResult();

    private PlanOutputs() {
    }

    public static PlanOutputs create() {
        return new PlanOutputs();
    }

    /** Writes target JSON (and index fields) into {@code target}, copying every value. */
    public PlanOutputs target(JVS target) {
        this.targetWriter = new JvsTargetWriter(target);
        this.indexSink = new JvsIndexSink(target);
        return this;
    }

    public PlanOutputs targetWriter(TargetWriter w) {
        this.targetWriter = w;
        return this;
    }

    public PlanOutputs indexSink(IndexSink s) {
        this.indexSink = s;
        return this;
    }

    /** Allows the run to change {@code source} in place (enrich, remove, redact). */
    public PlanOutputs editSource(JVS source) {
        this.editor = new JvsSourceEditor(source);
        return this;
    }

    public PlanOutputs editor(SourceEditor e) {
        this.editor = e;
        return this;
    }

    public PlanOutputs violations(ViolationCollector c) {
        this.violations = c;
        return this;
    }

    public PlanOutputs fingerprint(FingerprintCollector c) {
        this.fingerprint = c;
        return this;
    }

    public PlanOutputs documentStore(DocumentStore s) {
        this.documentStore = s;
        return this;
    }

    public PlanOutputs embeddingProvider(EmbeddingProvider p) {
        this.embeddingProvider = p;
        return this;
    }

    public PlanOutputs redactionKey(SecretKey k) {
        this.redactionKey = k;
        return this;
    }

    public PlanOutputs result(ProjectionResult r) {
        this.result = r;
        return this;
    }

    public TargetWriter targetWriter() {
        return targetWriter;
    }

    public IndexSink indexSink() {
        return indexSink;
    }

    public SourceEditor editor() {
        return editor;
    }

    public ViolationCollector violations() {
        return violations;
    }

    public FingerprintCollector fingerprint() {
        return fingerprint;
    }

    public DocumentStore documentStore() {
        return documentStore;
    }

    public EmbeddingProvider embeddingProvider() {
        return embeddingProvider;
    }

    public SecretKey redactionKey() {
        return redactionKey;
    }

    public ProjectionResult result() {
        return result;
    }

    Set<PlanKind.Output> missing(Set<PlanKind.Output> required) {
        Set<PlanKind.Output> m = EnumSet.noneOf(PlanKind.Output.class);
        for (PlanKind.Output o : required) {
            boolean present = switch (o) {
                case TARGET -> targetWriter != null && indexSink != null;
                case EDITOR -> editor != null;
                case VIOLATIONS -> violations != null;
                case FINGERPRINT -> fingerprint != null;
                case DOCUMENT_STORE -> documentStore != null;
                case EMBEDDING_PROVIDER -> embeddingProvider != null;
            };
            if (!present) {
                m.add(o);
            }
        }
        return m;
    }
}
