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

import tools.jackson.databind.JsonNode;

/**
 * HITORRO-4: an explicit output for the index projection kind, instead of a backend reaching into
 * {@code ProjectionContext.target}/{@code .source} directly and sharing node references with the
 * source document (today's {@code IndexerAction.project} does {@code on.set(field, val)} — storing
 * the source's own {@link JsonNode} instance, so a later mutation of the source shows up in the
 * already-"projected" target too).
 *
 * <p>{@link JvsIndexSink} is the only implementation in this repo (writes into a target JVS,
 * exactly the shape {@code IndexerAction} produces today, but with copied values — see its
 * Javadoc for the one documented difference this causes). A Lucene-backed implementation
 * (hitorro-index) and a Solr-backed one (hitorro-objretrieval) are the natural next
 * implementations of this same interface — not attempted in this pass; see
 * {@code docs/projection-engine-report.md}.</p>
 */
public interface IndexSink {

    /**
     * @param fieldName the computed index field name (already resolved via the method/lang/isMulti
     *                   convention a {@code SolrFieldType}-like field-type registry defines)
     * @param value      the value to index; implementations must not retain the caller's instance
     *                   by reference if it's mutable — copy it
     * @param lang       the language the value was projected under, or {@code null}
     * @param isMulti     whether this field is (or has become, after a prior {@code emit}) multi-valued
     */
    void emit(String fieldName, JsonNode value, String lang, boolean isMulti);
}
