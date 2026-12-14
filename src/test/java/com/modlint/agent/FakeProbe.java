// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.modlint.agent.collect.LoadView;
import com.modlint.agent.collect.SystemSource;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** A game server with fixed answers. */
public class FakeProbe implements ServerProbe {
    public String version = "0.8.1";
    public Integer players = 7;
    public long[] ticks = {20_000_000L, 22_000_000L, 25_000_000L, 48_000_000L};
    public List<Path> mods = new ArrayList<>();
    public List<Path> excluded = new ArrayList<>();

    @Override public String serverVersion() { return version; }
    @Override public Integer playerCount() { return players; }
    @Override public long[] recentTickLengthsNanos() { return ticks; }
    @Override public Collection<Path> modFileCandidates() { return mods; }
    @Override public Collection<Path> excludedFiles() { return excluded; }
    public LoadView load;
    @Override public LoadView loadView() { return load; }

    static final long GIB = 1024L * 1024L * 1024L;

    /** A Linux box in a Pterodactyl container: cgroup v2 limit 8 GiB, heap 6 GiB of which 2 GiB used. */
    public static SystemSource linuxPanel(String panelUuid) {
        Map<String, String> files = Map.of(
                "/proc/cpuinfo", "processor\t: 0\nmodel name\t: AMD EPYC 7763 64-Core Processor\n",
                "/proc/self/cgroup", "0::/\n",
                "/sys/fs/cgroup/memory.max", String.valueOf(8 * GIB));
        Map<String, String> env = Map.of("P_SERVER_UUID", panelUuid, "P_SERVER_LOCATION", "us-east");
        return new SystemSource(files::get, env::get, true, 25, () -> 6 * GIB, () -> 2 * GIB);
    }

    /** Windows: nothing under /proc, no panel, and a JVM without a heap limit. */
    public static SystemSource windowsBare() {
        return new SystemSource(p -> null, k -> null, false, 25, () -> Long.MAX_VALUE, () -> 512L * 1024 * 1024);
    }
}
