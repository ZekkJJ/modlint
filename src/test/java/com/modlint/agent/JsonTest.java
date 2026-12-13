// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.fails;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class JsonTest {
    public void testWriteTypes() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("s", "a\"b\\c\n\u0001\u2028");
        m.put("i", 42);
        m.put("l", 9_000_000_000L);
        m.put("d", 12.5);
        m.put("whole", 3.0);
        m.put("small", 0.001);
        m.put("t", true);
        m.put("n", null);
        m.put("list", Arrays.asList(1, "x", null));
        eq("{\"s\":\"a\\\"b\\\\c\\n\\u0001\\u2028\",\"i\":42,\"l\":9000000000,\"d\":12.5,\"whole\":3,\"small\":0.001,"
                + "\"t\":true,\"n\":null,\"list\":[1,\"x\",null]}", Json.write(m));
    }

    public void testNonFiniteRefused() {
        fails(IllegalArgumentException.class, () -> Json.write(Map.of("x", Double.NaN)));
    }

    public void testRoundTrip() {
        String text = "{\"a\":[1,2.5,-3e2,true,false,null],\"b\":{\"c\":\"\\u00e9\\n\\/\"}}";
        Map<String, Object> obj = Json.parseObject(text);
        eq(List.of(1L, 2.5, -300.0, true, false), ((List<?>) obj.get("a")).subList(0, 5));
        eq("é\n/", ((Map<?, ?>) obj.get("b")).get("c"));
        // 3.0 is written as 3 and reads back as a Long, so compare the text, which is stable.
        eq(Json.write(obj), Json.write(Json.parseObject(Json.write(obj))));
    }

    public void testRegisterAnswer() {
        Map<String, Object> obj = Json.parseObject("""
                {"serverId":"00000000-0000-4000-8000-000000000001","apiToken":"mlt_FAKE","claimCode":"TEST00",
                 "claimUrl":"https://www.modlint.com/claim/TEST00","claimExpiresAt":1765650000}""");
        eq("https://www.modlint.com/claim/TEST00", Json.string(obj, "claimUrl"));
        eq(1765650000L, Json.integer(obj, "claimExpiresAt"));
        eq(null, Json.integer(obj, "claimUrl"));
    }

    public void testRejectsBadInput() {
        for (String bad : new String[] {"", "{", "{\"a\":}", "[1,]", "{\"a\":1}x", "\"\u0001\"", "nul", "01x", "[" + "[".repeat(100) + "]".repeat(101)}) {
            fails(IllegalArgumentException.class, () -> Json.parse(bad));
        }
    }
}
