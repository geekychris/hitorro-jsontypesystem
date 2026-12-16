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
import com.hitorro.jsontypesystem.SolrFieldType;
import com.hitorro.jsontypesystem.SolrFieldTypes;
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.core.string.Fmt;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;

/** Index: same field-name computation as {@code IndexerAction}; emits copies through the run's index sink. */
public final class IndexPlanAction implements PlanAction {

    private final SolrFieldType sft;

    private IndexPlanAction(SolrFieldType sft) {
        this.sft = sft;
    }

    public static PlanAction create(Field field, Group group, Propaccess path) {
        SolrFieldTypes sfts = SolrFieldTypes.solrFieldTypeCache.get();
        if (sfts == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build PLAN index plan for field '%s' (path %s): solr_fields.json did not load.",
                    field.getName(), path));
        }
        SolrFieldType sft = sfts.get(group.getMethod());
        if (sft == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build PLAN index plan for field '%s' (path %s): index method '%s' has no "
                            + "entry in solr_fields.json.", field.getName(), path, group.getMethod()));
        }
        return new IndexPlanAction(sft);
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        JsonNode val = pc.read(path);
        if (val == null || val.isNull()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        path.getPathSansIndex(sb);
        sft.get(sb, lang, isMulti);
        pc.indexSink().emit(sb.toString(), val, lang, isMulti);
    }
}
