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

import com.hitorro.util.json.JsonMappers;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Explicit output of the fingerprint kind. Uses the legacy {@code FingerprintAction} byte layout
 * ({@code [4-byte BE path length][path][4-byte BE value length, -1 for absent][compact JSON value]})
 * so a digest matches legacy whenever the feed order does. Fed in the plan's walk order, which for
 * PLAN is declaration order.
 */
public final class FingerprintCollector {

    private final MessageDigest digest;

    public FingerprintCollector() {
        this("SHA-256");
    }

    public FingerprintCollector(String algorithm) {
        try {
            this.digest = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public void add(String path, JsonNode value) {
        byte[] pathBytes = path.getBytes(StandardCharsets.UTF_8);
        writeInt(pathBytes.length);
        digest.update(pathBytes);
        if (value == null || value.isNull()) {
            writeInt(-1);
        } else {
            byte[] valBytes = JsonMappers.json().writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            writeInt(valBytes.length);
            digest.update(valBytes);
        }
    }

    /** Finishes the digest; call once. */
    public String hex() {
        return HexFormat.of().formatHex(digest.digest());
    }

    private void writeInt(int v) {
        digest.update((byte) ((v >>> 24) & 0xff));
        digest.update((byte) ((v >>> 16) & 0xff));
        digest.update((byte) ((v >>> 8) & 0xff));
        digest.update((byte) (v & 0xff));
    }
}
