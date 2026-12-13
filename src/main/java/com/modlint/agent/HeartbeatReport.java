// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.modlint.agent.collect.SystemSource;
import com.modlint.agent.collect.TickStats;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The five-minute sample: POST /v1/agent/heartbeat. toJson() is the complete
 * payload. Tick times and the player count are null when the server cannot
 * report them: unknown is sent as unknown, never as a made-up number. The heap
 * figures always come from the JVM; without them there is no heartbeat.
 */
public record HeartbeatReport(long heapUsedMb, long heapMaxMb, Double msptP50, Double msptP95, Integer playerCount) {
    private static final long MB = 1024L * 1024L;
    private static final long MAX_MB = 16L * 1024L * 1024L;

    /** Either a report or the reason there is none. */
    public record Sample(HeartbeatReport report, String missing) {}

    public static Sample collect(ServerProbe probe, SystemSource sys) {
        long max = sys.maxHeapBytes().getAsLong();
        if (max <= 0 || max == Long.MAX_VALUE) return new Sample(null, "heap limit unknown");
        long used = Math.max(0, sys.usedHeapBytes().getAsLong());
        Integer players = probe.playerCount();
        if (players != null && players < 0) players = null;
        TickStats ticks = TickStats.fromNanos(probe.recentTickLengthsNanos());
        return new Sample(new HeartbeatReport(
                Math.min(used / MB, MAX_MB),
                Math.min(max / MB, MAX_MB),
                ticks == null ? null : ticks.msptP50(),
                ticks == null ? null : ticks.msptP95(),
                players == null ? null : Math.min(players, 100_000)), null);
    }

    public Map<String, Object> toJson() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("heapUsedMb", heapUsedMb);
        out.put("heapMaxMb", heapMaxMb);
        out.put("msptP50", msptP50);
        out.put("msptP95", msptP95);
        out.put("playerCount", playerCount);
        return out;
    }
}
