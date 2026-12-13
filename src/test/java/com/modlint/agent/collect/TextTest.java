// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;

public class TextTest {
    public void testTrimsAndCollapses() {
        eq("a b c", Text.clean("  a \t b\n\nc  ", 10));
    }

    public void testJavaScriptWhitespaceIsTrimmedToo() {
        // Zod's trim() also removes these; cleaning them here keeps the API's parsed value equal to what was sent.
        eq("x", Text.clean("\u00A0\uFEFFx\u202F", 10));
    }

    public void testControlCharactersBecomeSpaces() {
        eq("a b", Text.clean("a\u0000\u0085b", 10));
    }

    public void testLimits() {
        isNull(Text.clean(null, 10));
        isNull(Text.clean("", 10));
        isNull(Text.clean(" \n ", 10));
        isNull(Text.clean("12345678901", 10));
        eq("1234567890", Text.clean("1234567890", 10));
    }

    public void testUnicodeKept() {
        eq("Café Ω", Text.clean("Café Ω", 10));
    }
}
