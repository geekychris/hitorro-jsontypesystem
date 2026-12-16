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

import com.hitorro.jsontypesystem.BaseT;

import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * A projection kind, registered once by name: which groups it selects, how to build its action,
 * what a failure means, the order it walks in, its default tag selection, the outputs it needs,
 * and an optional finisher run after the walk ({@code true} = the walk failed).
 */
public record PlanKind(String name, Predicate<BaseT> groupSelector, PlanActionFactory actionFactory,
                       ErrorPolicy errorPolicy, WalkOrder walkOrder, TagSelection defaultTags,
                       Set<Output> requires, BiConsumer<PlanProjectionContext, Boolean> finisher) {

    /** An output a kind cannot run without; checked before the walk starts. */
    public enum Output { TARGET, EDITOR, VIOLATIONS, FINGERPRINT, DOCUMENT_STORE, EMBEDDING_PROVIDER }

    public PlanKind(String name, Predicate<BaseT> groupSelector, PlanActionFactory actionFactory,
                    ErrorPolicy errorPolicy, WalkOrder walkOrder, TagSelection defaultTags, Set<Output> requires) {
        this(name, groupSelector, actionFactory, errorPolicy, walkOrder, defaultTags, requires, null);
    }
}
