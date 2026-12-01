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

import com.hitorro.jsontypesystem.BaseT;
import com.hitorro.jsontypesystem.Type;
import com.hitorro.jsontypesystem.grouppredicates.GroupNameFilter;
import com.hitorro.jsontypesystem.projections.plan.PlanIndexerFactory;
import com.hitorro.util.core.iterator.mappers.BaseMapper;

import java.util.function.Predicate;

public class IndexExecutionBuilderMapper extends BaseProjectionFactoryMapper<IndexerAction> {
    public static BaseMapper<Type, ExecutionBuilder> me = new IndexExecutionBuilderMapper();

    public IndexExecutionBuilderMapper() {
        predicate = (Predicate<BaseT>) GroupNameFilter.indexFilter;
    }

    @Override
    protected boolean supportsPlanEngine() {
        // The jsontypesystem "index" kind is the one differentially proven this pass
        // (IndexProjectionDifferentialTest / IndexProjectionJqwikTest) -- see
        // BaseProjectionFactoryMapper#supportsPlanEngine for why this matters.
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ExecutionBuilder<IndexerAction> getFactory() {
        // HITORRO-4: under the PLAN engine, the index kind writes through PlanIndexerAction
        // (IndexSink + copied values) instead of IndexerAction's direct on.set(field, val)
        // source-node reference. Both are plain ExecutorActions stored in an untyped
        // ExecutorAction[] by ExecutionNode, so the raw-to-generic cast here is safe: nothing
        // downstream narrows an element back to IndexerAction specifically.
        if (usePlanEngine()) {
            return new ExecutionBuilder(new PlanIndexerFactory());
        }
        return new ExecutionBuilder(new IndexerFactory());
    }
}
