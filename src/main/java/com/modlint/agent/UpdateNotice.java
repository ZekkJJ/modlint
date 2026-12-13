// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Update notifier. The API's boot and heartbeat answers may carry
 * {@code "latestAgent": {"version": "X.Y.Z", "url": "..."}}. The agent only
 * reads that field: it makes no request of its own, never contacts GitHub and
 * never downloads anything. Anything that does not look exactly right is ignored.
 */
public record UpdateNotice(String version, String url) {
    static final String RELEASES = "https://github.com/ZekkJJ/modlint/releases/";
    /** Plain MAJOR.MINOR.PATCH, no leading zeros, nothing before or after. */
    private static final Pattern SEMVER = Pattern.compile("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})");

    /**
     * Returns a notice when the answer names a valid version newer than
     * {@code current}, else null. The link is kept only when it is this
     * project's release page for exactly that version, tagged {@code vX.Y.Z} or
     * {@code agent-vX.Y.Z}, or its latest-release page; otherwise only the
     * version is shown.
     */
    public static UpdateNotice from(String responseBody, String current) {
        if (responseBody == null || responseBody.isBlank()) return null;
        Object latest;
        try {
            latest = Json.parseObject(responseBody).get("latestAgent");
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (!(latest instanceof Map<?, ?> m) || !(m.get("version") instanceof String v)) return null;
        if (!SEMVER.matcher(v).matches() || compare(v, current) <= 0) return null;
        String url = m.get("url") instanceof String u
                && (u.equals(RELEASES + "tag/v" + v) || u.equals(RELEASES + "tag/agent-v" + v)
                        || u.equals(RELEASES + "latest")) ? u : null;
        return new UpdateNotice(v, url);
    }

    /** Semver order of two MAJOR.MINOR.PATCH strings; a malformed one sorts first. */
    static int compare(String a, String b) {
        long[] x = parts(a);
        long[] y = parts(b);
        if (x == null || y == null) return x == null ? (y == null ? 0 : -1) : 1;
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) return Long.compare(x[i], y[i]);
        }
        return 0;
    }

    private static long[] parts(String v) {
        Matcher m = v == null ? null : SEMVER.matcher(v);
        if (m == null || !m.matches()) return null;
        return new long[] {Long.parseLong(m.group(1)), Long.parseLong(m.group(2)), Long.parseLong(m.group(3))};
    }

    public String line(String current) {
        return "ModLint Agent " + version + " is available (this server runs " + current + ")"
                + (url == null ? "." : ": " + url);
    }
}
