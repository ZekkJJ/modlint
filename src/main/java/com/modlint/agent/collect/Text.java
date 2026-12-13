// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

/**
 * Normalizes free text the way the API's validator expects it: trimmed, at least
 * one character, at most {@code max} UTF-16 units, no control characters.
 * Anything that does not fit becomes null, which the API stores as unknown.
 */
public final class Text {
    private Text() {}

    public static String clean(String raw, int max) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder(Math.min(raw.length(), max + 16));
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (isSpaceLike(c)) {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (pendingSpace) out.append(' ');
            pendingSpace = false;
            out.append(c);
        }
        if (out.length() == 0 || out.length() > max) return null;
        return out.toString();
    }

    /** Whitespace in the Java or JavaScript sense, plus every control character. */
    static boolean isSpaceLike(char c) {
        return Character.isWhitespace(c)
                || Character.isSpaceChar(c)
                || Character.getType(c) == Character.CONTROL
                || c == '\uFEFF';
    }
}
