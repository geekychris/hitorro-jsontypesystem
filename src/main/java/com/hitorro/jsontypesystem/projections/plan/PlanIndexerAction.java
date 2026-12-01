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
import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.SolrFieldType;
import com.hitorro.jsontypesystem.SolrFieldTypes;
import com.hitorro.jsontypesystem.executors.ExecutionBuilder;
import com.hitorro.jsontypesystem.executors.ExecutorAction;
import com.hitorro.jsontypesystem.executors.ProjectionContext;
import com.hitorro.util.core.Log;
import com.hitorro.util.core.string.Fmt;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;

/**
 * The PLAN-engine equivalent of {@code IndexerAction}: same field-name computation (same
 * {@link SolrFieldType}/method/lang/isMulti convention), same fail-loud-at-build-time check for a
 * missing field type, but writes through an {@link IndexSink} instead of
 * {@code ((ObjectNode) pc.target.getJsonNode()).set(field, val)} — see {@link JvsIndexSink} for
 * the one documented behavior difference (copied values, not shared references).
 */
public class PlanIndexerAction implements ExecutorAction<ExecutionBuilder> {
    private final Field field;
    private final SolrFieldType sft;

    public PlanIndexerAction(final Field field, Group group, final Propaccess path) {
        this.field = field;
        SolrFieldTypes sfts = SolrFieldTypes.solrFieldTypeCache.get();
        String method = group.getMethod();
        if (sfts == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build PLAN index plan for field '%s' (path %s): solr_fields.json did not load.",
                    field.getName(), path));
        }
        sft = sfts.get(method);
        if (sft == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build PLAN index plan for field '%s' (path %s): index method '%s' has no "
                            + "entry in solr_fields.json.", field.getName(), path, method));
        }
    }

    @Override
    public void project(final ProjectionContext pc, final Propaccess path, final boolean isMulti, final String lang) {
        try {
            JsonNode val = pc.source.get(path);
            if (val != null && !val.isNull()) {
                pc.sb.setLength(0);
                path.getPathSansIndex(pc.sb);
                sft.get(pc.sb, lang, isMulti);
                String fieldName = pc.sb.toString();
                new JvsIndexSink(pc.target).emit(fieldName, val, lang, isMulti);
            }
        } catch (PropaccessError propaccessError) {
            Log.util.error("PlanIndexerAction projection failed for path %s: %s",
                    path, propaccessError.getMessage());
        }
    }
}
