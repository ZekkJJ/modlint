// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;

import java.util.HashMap;
import java.util.Map;

public class CgroupMemoryTest {
    static final long GIB = 1024L * 1024L * 1024L;

    /** A fake filesystem: path to file text. */
    static Map<String, String> fs(String... pathsAndTexts) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < pathsAndTexts.length; i += 2) m.put(pathsAndTexts[i], pathsAndTexts[i + 1]);
        return m;
    }

    public void testV2ContainerRootLimit() {
        // Pterodactyl/Docker with a cgroup namespace: the container sees itself as "/".
        var files = fs("/proc/self/cgroup", "0::/\n", "/sys/fs/cgroup/memory.max", (8 * GIB) + "\n");
        eq(8192L, CgroupMemory.limitMb(files::get));
    }

    public void testV2MaxMeansNoLimit() {
        var files = fs("/proc/self/cgroup", "0::/\n", "/sys/fs/cgroup/memory.max", "max\n");
        isNull(CgroupMemory.limitMb(files::get));
    }

    public void testV2NestedTakesSmallestOnTheWayUp() {
        var files = fs(
                "/proc/self/cgroup", "0::/system.slice/hytale.service\n",
                "/sys/fs/cgroup/system.slice/hytale.service/memory.max", "max\n",
                "/sys/fs/cgroup/system.slice/memory.max", (4 * GIB) + "\n");
        eq(4096L, CgroupMemory.limitMb(files::get));
    }

    public void testV2HostPathMissingInsideContainerFallsBackToMountRoot() {
        // cgroupns=host: /proc/self/cgroup shows the host path, the mount shows the container group.
        var files = fs(
                "/proc/self/cgroup", "0::/system.slice/docker-abc123.scope\n",
                "/sys/fs/cgroup/memory.max", (6 * GIB) + "\n");
        eq(6144L, CgroupMemory.limitMb(files::get));
    }

    public void testV1Limit() {
        var files = fs(
                "/proc/self/cgroup", "12:pids:/docker/abc\n4:memory:/docker/abc\n1:name=systemd:/docker/abc\n",
                "/sys/fs/cgroup/memory/memory.limit_in_bytes", String.valueOf(2 * GIB));
        eq(2048L, CgroupMemory.limitMb(files::get));
    }

    public void testV1UnlimitedIsNull() {
        var files = fs(
                "/proc/self/cgroup", "4:memory:/\n",
                "/sys/fs/cgroup/memory/memory.limit_in_bytes", "9223372036854771712\n");
        isNull(CgroupMemory.limitMb(files::get));
    }

    public void testV2WinsOverV1() {
        var files = fs(
                "/proc/self/cgroup", "0::/\n4:memory:/\n",
                "/sys/fs/cgroup/memory.max", String.valueOf(3 * GIB),
                "/sys/fs/cgroup/memory/memory.limit_in_bytes", String.valueOf(GIB));
        eq(3072L, CgroupMemory.limitMb(files::get));
    }

    public void testNothingReadableIsNull() {
        isNull(CgroupMemory.limitMb(fs()::get));
    }

    public void testGarbageAndTinyValuesAreNull() {
        isNull(CgroupMemory.limitMb(fs("/sys/fs/cgroup/memory.max", "lots")::get));
        isNull(CgroupMemory.limitMb(fs("/sys/fs/cgroup/memory.max", "1024")::get)); // under 1 MB
        isNull(CgroupMemory.limitMb(fs("/sys/fs/cgroup/memory.max", "-5")::get));
    }

    public void testSuspiciousSelfPathIsIgnored() {
        eq("/", CgroupMemory.selfPath("0::/../../etc\n", true));
        eq("/", CgroupMemory.selfPath("0::relative\n", true));
        eq("/a/b", CgroupMemory.selfPath("0::/a/b/\n", true));
        eq("/x", CgroupMemory.selfPath("3:cpu,memory:/x\n", false));
        eq("/", CgroupMemory.selfPath("3:cpu:/x\n", false));
    }
}
