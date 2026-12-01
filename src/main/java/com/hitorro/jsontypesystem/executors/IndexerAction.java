/*
 * Copyright (c) 2006-2025 Chris Collins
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
package com.hitorro.jsontypesystem.executors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import com.hitorro.jsontypesystem.Field;
import com.hitorro.jsontypesystem.Group;
import com.hitorro.jsontypesystem.SolrFieldType;
import com.hitorro.jsontypesystem.SolrFieldTypes;
import com.hitorro.util.core.Log;
import com.hitorro.util.core.string.Fmt;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import com.hitorro.util.json.keys.propaccess.PropaccessError;

public class IndexerAction implements ExecutorAction<ExecutionBuilder> {
    protected Group group;
    protected Field field;
    private SolrFieldType sft;
    private String method;

    public IndexerAction(final Field field, Group group, final Propaccess path) {
        this.group = group;
        this.field = field;
        SolrFieldTypes sfts = SolrFieldTypes.solrFieldTypeCache.get();
        method = group.getMethod();
        if (sfts == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build index plan for field '%s' (path %s): solr_fields.json did not load "
                            + "(SolrFieldTypes.solrFieldTypeCache is empty). Fix the config instead of "
                            + "silently indexing with a null field type.", field.getName(), path));
        }
        sft = sfts.get(method);
        if (sft == null) {
            throw new IllegalStateException(Fmt.S(
                    "Cannot build index plan for field '%s' (path %s): index method '%s' has no entry "
                            + "in solr_fields.json. A plan built with a null field type would NPE on every "
                            + "subsequent projection call instead of failing at build time.",
                    field.getName(), path, method));
        }
    }


    public void project(ProjectionContext pc, Propaccess path, final boolean isMulti, final String lang) {
        try {
            JsonNode val = pc.source.get(path);

            if (val != null && !val.isNull()) {
                pc.sb.setLength(0);
                path.getPathSansIndex(pc.sb);
                sft.get(pc.sb, lang, isMulti);
                String field = pc.sb.toString();
                ObjectNode on = (ObjectNode) pc.target.getJsonNode();
                JsonNode n = on.get(field);
                if (n == null) {
                    // First value — store the node directly (preserves type: text, long, etc.)
                    on.set(field, val);
                } else {
                    // Multi-valued — promote to array
                    ArrayNode arr;
                    if (n.isArray()) {
                        arr = (ArrayNode) n;
                    } else {
                        arr = JsonNodeFactory.instance.arrayNode();
                        arr.add(n);
                        on.set(field, arr);
                    }
                    arr.add(val);
                }
            }
        } catch (PropaccessError propaccessError) {
            Log.util.error("IndexerAction projection failed for path %s: %s",
                    path, propaccessError.getMessage());
        }
    }
}
