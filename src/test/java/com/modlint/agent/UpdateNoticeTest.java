// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

public class UpdateNoticeTest {
    private static String body(String version, String url) {
        return "{\"ok\":true,\"latestAgent\":{\"version\":" + Json.write(version) + ",\"url\":" + Json.write(url) + "}}";
    }

    private static final String TAG = "https://github.com/ZekkJJ/modlint/releases/tag/v";

    public void testNewerVersionWithItsReleaseLink() {
        UpdateNotice n = UpdateNotice.from(body("0.2.0", TAG + "0.2.0"), "0.1.0");
        eq("0.2.0", n.version());
        eq(TAG + "0.2.0", n.url());
        eq("ModLint Agent 0.2.0 is available (this server runs 0.1.0): " + TAG + "0.2.0", n.line("0.1.0"));
        eq("https://github.com/ZekkJJ/modlint/releases/tag/agent-v0.2.0",
                UpdateNotice.from(body("0.2.0", "https://github.com/ZekkJJ/modlint/releases/tag/agent-v0.2.0"), "0.1.0").url());
        eq("https://github.com/ZekkJJ/modlint/releases/latest",
                UpdateNotice.from(body("1.0.0", "https://github.com/ZekkJJ/modlint/releases/latest"), "0.1.0").url());
    }

    public void testSameOrOlderVersionIsIgnored() {
        isNull(UpdateNotice.from(body("0.1.0", TAG + "0.1.0"), "0.1.0"));
        isNull(UpdateNotice.from(body("0.0.9", TAG + "0.0.9"), "0.1.0"));
        isNull(UpdateNotice.from(body("0.9.0", TAG + "0.9.0"), "0.10.0"));
        eq("0.10.0", UpdateNotice.from(body("0.10.0", TAG + "0.10.0"), "0.9.9").version());
    }

    public void testNoOrBrokenFieldIsIgnored() {
        isNull(UpdateNotice.from("{\"ok\":true,\"nextAfterSec\":240}", "0.1.0"));
        isNull(UpdateNotice.from("{\"ok\":true,\"latestAgent\":null}", "0.1.0"));
        isNull(UpdateNotice.from("{\"latestAgent\":\"0.2.0\"}", "0.1.0"));
        isNull(UpdateNotice.from("{\"latestAgent\":{\"version\":2}}", "0.1.0"));
        isNull(UpdateNotice.from("not json", "0.1.0"));
        isNull(UpdateNotice.from("", "0.1.0"));
        isNull(UpdateNotice.from(null, "0.1.0"));
    }

    public void testOnlyStrictSemverIsShown() {
        for (String bad : new String[] {"v0.2.0", "0.2", "0.2.0-beta", "0.2.0+x", "00.2.0", "0.2.0 ", " 0.2.0",
                "0.2.0\n", "1.2.3.4", "9999999999.0.0", "0.2.0\u202E", "<b>0.2.0</b>", ""}) {
            isNull(UpdateNotice.from(body(bad, TAG + "0.2.0"), "0.1.0"));
        }
    }

    public void testOnlyThisProjectsReleasePageIsPrinted() {
        for (String bad : new String[] {
            "https://github.com/ZekkJJ/modlint/releases/tag/v0.3.0", // another version than announced
            "https://github.com/ZekkJJ/modlint/releases/tag/agent-v0.3.0",
            "https://github.com/ZekkJJ/modlint/releases/tag/agentv0.2.0",
            "https://github.com/ZekkJJ/modlint/releases/tag/scanner-v0.2.0",
            "https://github.com/ZekkJJ/modlint/releases/tag/v0.2.0/../../../../evil",
            "https://github.com/ZekkJJ/modlint/releases/tag/v0.2.0?x=1",
            "https://github.com/ZekkJJ/modlint-fork/releases/tag/v0.2.0",
            "https://github.com.evil.example/ZekkJJ/modlint/releases/tag/v0.2.0",
            "http://github.com/ZekkJJ/modlint/releases/tag/v0.2.0",
            "https://github.com/ZekkJJ/modlint/releases/download/v0.2.0/agent.jar",
            "https://github.com/ZekkJJ/modlint/releases/tag/v0.2.0\nfake log line",
            "javascript:alert(1)",
        }) {
            UpdateNotice n = UpdateNotice.from(body("0.2.0", bad), "0.1.0");
            eq("0.2.0", n.version());
            isNull(n.url());
            isTrue("no link printed", n.line("0.1.0").endsWith("(this server runs 0.1.0)."));
        }
    }

    public void testCompare() {
        isTrue("patch", UpdateNotice.compare("0.1.1", "0.1.0") > 0);
        isTrue("numeric, not text", UpdateNotice.compare("0.1.10", "0.1.9") > 0);
        isTrue("major wins", UpdateNotice.compare("1.0.0", "0.99.99") > 0);
        eq(0, UpdateNotice.compare("2.3.4", "2.3.4"));
        isTrue("malformed current sorts first", UpdateNotice.compare("0.0.1", "dev") > 0);
    }
}
