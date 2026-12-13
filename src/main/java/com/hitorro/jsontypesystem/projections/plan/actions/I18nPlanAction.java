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
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.json.JsonValues;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.StringNode;

/** I18n: flattens an MLS envelope to the language's text, written to the target. */
public final class I18nPlanAction implements PlanAction {

    public static PlanAction create(Field field, Group group, Propaccess path) {
        return new I18nPlanAction();
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) {
        JsonNode val = pc.read(path);
        if (val == null || val.isNull() || !val.isObject()) {
            return;
        }
        JsonNode mlsArr = val.get("mls");
        if (mlsArr == null || !mlsArr.isArray() || mlsArr.isEmpty()) {
            return;
        }
        String text = pickText(mlsArr, lang);
        if (text != null) {
            pc.writer().set(path, new StringNode(text));
        }
    }

    /** Same preference as legacy {@code I18nAction.pickText}: requested language, then en, then first valid entry. */
    public static String pickText(JsonNode mlsArr, String preferredLang) {
        String preferredText = null;
        String englishText = null;
        String firstValidText = null;
        for (JsonNode entry : mlsArr) {
            if (entry == null || !entry.isObject()) {
                continue;
            }
            JsonNode langNode = entry.get("lang");
            JsonNode textNode = entry.get("text");
            if (langNode == null || !langNode.isString() || textNode == null || !textNode.isString()) {
                continue;
            }
            String l = JsonValues.textValue(langNode);
            String t = JsonValues.textValue(textNode);
            if (preferredLang != null && preferredLang.equalsIgnoreCase(l) && preferredText == null) {
                preferredText = t;
            }
            if ("en".equalsIgnoreCase(l) && englishText == null) {
                englishText = t;
            }
            if (firstValidText == null) {
                firstValidText = t;
            }
        }
        if (preferredText != null) {
            return preferredText;
        }
        return englishText != null ? englishText : firstValidText;
    }
}
