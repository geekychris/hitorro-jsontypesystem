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
import com.hitorro.jsontypesystem.executors.RedactAction.RedactionFailedException;
import com.hitorro.jsontypesystem.projections.plan.PlanAction;
import com.hitorro.jsontypesystem.projections.plan.PlanProjectionContext;
import com.hitorro.util.json.JsonMappers;
import com.hitorro.util.json.keys.propaccess.Propaccess;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Redact in place, fail closed, in two phases so a failure can never leave a mix of raw and redacted
 * values: during the walk each selected path is recorded and its replacement computed (on copies,
 * nothing written); after the walk {@link #finish} applies every replacement. If anything failed,
 * in any mode, every selected path is overwritten with {@code "***"} and
 * {@link RedactionFailedException} is thrown. Replacements are computed from the original values
 * (legacy computed a parent's hash after its children had been redacted).
 */
public final class RedactPlanAction implements PlanAction {

    public static final String KIND = "redact";
    private static final String MASK = "***";

    private final String mode;

    private RedactPlanAction(String mode) {
        this.mode = mode;
    }

    public static PlanAction create(Field field, Group group, Propaccess path) {
        String method = group == null ? null : group.getMethod();
        return new RedactPlanAction(method == null || method.isEmpty() ? "mask" : method);
    }

    /** Per-walk queue of selected paths and their computed replacements. */
    static final class Pending {
        final List<String> paths = new ArrayList<>();
        final List<JsonNode> replacements = new ArrayList<>();
    }

    @Override
    public void apply(PlanProjectionContext pc, Propaccess path, boolean isMulti, String lang) throws Exception {
        Pending pending = pc.state(Pending.class, Pending::new);
        String where = path.toString();
        JsonNode val;
        try {
            val = pc.read(path);
        } catch (RuntimeException e) {
            // Cannot tell whether a value is there: treat the path as selected so it gets scrubbed.
            pending.paths.add(where);
            pending.replacements.add(null);
            throw e;
        }
        if (val == null || val.isNull()) {
            return;
        }
        pending.paths.add(where);
        int slot = pending.replacements.size();
        pending.replacements.add(null);
        String json = JsonMappers.json().writeValueAsString(val);
        JsonNode replacement = switch (mode) {
            case "hash" -> JsonNodeFactory.instance.stringNode(sha256Hex(json));
            case "hmac" -> JsonNodeFactory.instance.stringNode(hmacSha256Hex(json, pc.outputs().redactionKey()));
            case "null" -> JsonNodeFactory.instance.nullNode();
            default -> JsonNodeFactory.instance.stringNode(MASK);
        };
        pending.replacements.set(slot, replacement);
    }

    /** Phase two; registered as the kind's finisher. */
    public static void finish(PlanProjectionContext pc, Boolean walkFailed) {
        Pending pending = pc.stateOrNull(Pending.class);
        if (pending == null) {
            return;
        }
        boolean failed = walkFailed || pc.failedClosed(KIND);
        Throwable cause = null;
        if (!failed) {
            try {
                for (int i = 0; i < pending.paths.size(); i++) {
                    pc.editSet(pending.paths.get(i), pending.replacements.get(i));
                }
            } catch (RuntimeException e) {
                failed = true;
                cause = e;
            }
        }
        if (!failed) {
            return;
        }
        int unscrubbed = 0;
        JsonNode mask = JsonNodeFactory.instance.stringNode(MASK);
        for (String p : pending.paths) {
            try {
                pc.editSet(p, mask);
            } catch (RuntimeException e) {
                unscrubbed++;
                if (cause == null) {
                    cause = e;
                }
            }
        }
        pc.result().fail(KIND, "", "redaction failed; " + pending.paths.size() + " selected path(s) overwritten with "
                + MASK + (unscrubbed > 0 ? ", " + unscrubbed + " could NOT be overwritten" : ""));
        throw new RedactionFailedException("Redaction failed; selected fields were masked instead", cause);
    }

    private static String sha256Hex(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new RedactionFailedException("SHA-256 unavailable", e);
        }
    }

    private static String hmacSha256Hex(String s, SecretKey key) {
        if (key == null) {
            throw new RedactionFailedException("hmac redaction mode requires a SecretKey (PlanOutputs.redactionKey)");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(s.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new RedactionFailedException("HMAC-SHA-256 failed", e);
        }
    }
}
