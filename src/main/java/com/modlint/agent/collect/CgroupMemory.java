// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.util.function.Function;

/**
 * Finds the memory limit of the cgroup this process runs in: cgroup v2 first,
 * then v1. A container panel such as Pterodactyl sets this limit, so it is the
 * RAM the server can really use. No limit, or an unreadable one, gives null.
 */
public final class CgroupMemory {
    static final String ROOT = "/sys/fs/cgroup";
    static final long MB = 1024L * 1024L;
    /** Same ceiling as the API: 16 TB expressed in MB. */
    static final long MAX_MB = 16L * 1024L * 1024L;
    /** cgroup v1 reports "no limit" as a page-rounded Long.MAX_VALUE. */
    static final long V1_UNLIMITED = 1L << 62;
    private static final int MAX_DEPTH = 32;

    private CgroupMemory() {}

    /**
     * @param read returns a file's text, or null when it does not exist or cannot be read
     * @return the effective limit in MB, or null
     */
    public static Long limitMb(Function<String, String> read) {
        String self = read.apply("/proc/self/cgroup");
        Long v2 = v2LimitBytes(read, self);
        Long bytes = v2 != null ? v2 : v1LimitBytes(read, self);
        if (bytes == null) return null;
        long mb = bytes / MB;
        return mb >= 1 && mb <= MAX_MB ? mb : null;
    }

    static Long v2LimitBytes(Function<String, String> read, String procSelfCgroup) {
        String path = selfPath(procSelfCgroup, true);
        return walk(read, path, ROOT, "memory.max", false);
    }

    static Long v1LimitBytes(Function<String, String> read, String procSelfCgroup) {
        String path = selfPath(procSelfCgroup, false);
        return walk(read, path, ROOT + "/memory", "memory.limit_in_bytes", true);
    }

    /**
     * The effective limit is the smallest one on the way from this cgroup up to
     * the root. Inside a container the cgroup mount usually shows only the
     * container's own group, so the path from /proc/self/cgroup may not exist
     * there; the walk then ends at the mount root, which holds the right file.
     */
    private static Long walk(Function<String, String> read, String path, String mount, String file, boolean v1) {
        Long min = null;
        String dir = path;
        for (int depth = 0; depth < MAX_DEPTH; depth++) {
            String text = read.apply(mount + ("/".equals(dir) ? "" : dir) + "/" + file);
            Long limit = parseLimit(text, v1);
            if (limit != null && (min == null || limit < min)) min = limit;
            if ("/".equals(dir)) break;
            int slash = dir.lastIndexOf('/');
            dir = slash <= 0 ? "/" : dir.substring(0, slash);
        }
        return min;
    }

    /** "max", empty, garbage or the v1 "unlimited" value give null. */
    static Long parseLimit(String text, boolean v1) {
        if (text == null) return null;
        String t = text.trim();
        if (t.isEmpty() || "max".equals(t)) return null;
        try {
            long n = Long.parseLong(t);
            if (n <= 0 || (v1 && n >= V1_UNLIMITED)) return null;
            return n;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Extracts this process's cgroup path from /proc/self/cgroup. v2 uses the
     * "0::/path" line; v1 uses the line whose controller list has "memory".
     * Anything odd falls back to "/".
     */
    static String selfPath(String procSelfCgroup, boolean v2) {
        if (procSelfCgroup == null) return "/";
        for (String line : procSelfCgroup.split("\\R")) {
            int first = line.indexOf(':');
            int second = first < 0 ? -1 : line.indexOf(':', first + 1);
            if (second < 0) continue;
            String id = line.substring(0, first);
            String controllers = line.substring(first + 1, second);
            String path = line.substring(second + 1).trim();
            boolean match = v2
                    ? "0".equals(id) && controllers.isEmpty()
                    : (',' + controllers + ',').contains(",memory,");
            if (match) return sanePath(path);
        }
        return "/";
    }

    private static String sanePath(String path) {
        if (!path.startsWith("/") || path.contains("..") || path.contains("\0")) return "/";
        String p = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return p.isEmpty() ? "/" : p;
    }
}
