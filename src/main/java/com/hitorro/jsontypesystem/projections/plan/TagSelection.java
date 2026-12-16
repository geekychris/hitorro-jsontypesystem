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
import com.hitorro.jsontypesystem.executors.GroupTagPredicates;

import java.util.Set;
import java.util.function.Predicate;

/**
 * HITORRO-4: one tag-selection rule, used by every PLAN-registered kind, replacing the three
 * divergent "what does 'no tags requested' mean" defaults the study found: hitorro-objretrieval's
 * {@code BaseProjectionMapper} uses basic-plus-untagged, {@link GroupTagPredicates#anyOfOrUntagged}
 * called with an empty set degrades to "everything", and hitorro-index's Lucene path ignores tags
 * entirely. A {@link ProjectionKindRegistry} registration declares its default explicitly instead
 * of each caller guessing.
 */
public final class TagSelection {

    /** No tag filtering at all — every group for the kind's own group-name predicate runs. */
    public static final TagSelection ALL = new TagSelection(GroupTagPredicates.anyGroup(), "all", null);
    // Explicit defaults per caller (HITORRO-72):
    //   ProjectionRunner / registry callers that pass nothing: ALL (what a direct legacy mapper does).
    //   objretrieval enrich/remove (and FixupRetriever through them): objretrievalDefault(tags).
    //   index/Lucene: ignores tags (kind selector only), so its PlanKind default is ALL.

    private final Predicate<BaseT> predicate;
    private final String mode;
    private final Set<String> tags;

    private TagSelection(Predicate<BaseT> predicate, String mode, Set<String> tags) {
        this.predicate = predicate;
        this.mode = mode;
        this.tags = tags;
    }

    /** Groups tagged with any of {@code tags}, plus untagged groups — hitorro-objretrieval's
     *  historical "basic" default, generalised to an explicit tag set. */
    public static TagSelection anyOfOrUntagged(Set<String> tags) {
        return new TagSelection(GroupTagPredicates.anyOfOrUntagged(tags), "anyOfOrUntagged", tags);
    }

    /** Groups tagged with any of {@code tags}; untagged groups are excluded. */
    public static TagSelection anyOf(Set<String> tags) {
        return new TagSelection(GroupTagPredicates.anyOf(tags), "anyOf", tags);
    }

    /**
     * The rule objretrieval's {@code BaseProjectionMapper} has always applied: no tags requested
     * means {@code basic} plus untagged groups; otherwise the given tags plus untagged groups.
     * (Unlike {@link #anyOfOrUntagged} called with an empty set, which selects every group.)
     */
    public static TagSelection objretrievalDefault(String... tags) {
        if (tags == null || tags.length == 0) {
            return basic();
        }
        return anyOfOrUntagged(Set.of(tags));
    }

    /** {@code basic}-tagged groups plus untagged groups. */
    public static TagSelection basic() {
        return anyOfOrUntagged(Set.of("basic"));
    }

    public Predicate<BaseT> predicate() {
        return predicate;
    }

    /** Stable key for cache naming — see {@link ProjectionKindRegistry}. Distinguishes both mode
     *  (all / anyOf / anyOfOrUntagged) and the tag set, so two selections that would behave
     *  differently never collide on the same shared {@code Type.getExecBuilderCache} entry. */
    public String cacheKeySuffix() {
        if (tags == null || tags.isEmpty()) {
            return mode;
        }
        return mode + ":" + String.join(",", tags.stream().sorted().toList());
    }
}
