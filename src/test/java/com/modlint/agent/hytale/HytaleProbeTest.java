// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Runs the probe against the stub server; the real API shapes are checked by tools/api-check.ts. */
public class HytaleProbeTest {
    static final long SEC = 1_000_000_000L;

    static final class FakeWorld extends TickingThread {
        FakeWorld(HistoricMetric m) { super(m); }
    }

    public void testPickPeriod() {
        long[] periods = {10 * SEC, 60 * SEC, 300 * SEC, 3600 * SEC};
        eq(2, HytaleProbe.pickPeriod(periods, 300 * SEC));
        eq(3, HytaleProbe.pickPeriod(periods, 900 * SEC));
        eq(1, HytaleProbe.pickPeriod(new long[] {10 * SEC, 60 * SEC}, 300 * SEC)); // none long enough: longest
        eq(0, HytaleProbe.pickPeriod(new long[] {600 * SEC, 60 * SEC}, 300 * SEC));
    }

    public void testTickLengthsPooledAcrossWorlds() {
        long[] periods = {60 * SEC, 300 * SEC};
        HistoricMetric a = new HistoricMetric(periods, new long[][] {{1}, {10_000_000L, 12_000_000L}});
        HistoricMetric b = new HistoricMetric(periods, new long[][] {{1}, {40_000_000L}});
        Map<String, Object> worlds = new LinkedHashMap<>();
        worlds.put("default", new FakeWorld(a));
        worlds.put("nether", new FakeWorld(b));
        worlds.put("not-a-world", "x");
        Universe.harnessInstall(3, worlds);
        HytaleProbe probe = new HytaleProbe(null);
        eq(3, probe.playerCount());
        long[] ticks = probe.recentTickLengthsNanos();
        eq(3, ticks.length);
        eq(62_000_000L, ticks[0] + ticks[1] + ticks[2]);
    }

    public void testNoWorldsIsUnknown() {
        Universe.harnessInstall(0, Map.of());
        isNull(new HytaleProbe(null).recentTickLengthsNanos());
    }

    public void testExcludesSelfAndServerJar() {
        Path self = Path.of("ModLintAgent.jar");
        HytaleProbe probe = new HytaleProbe(self);
        isTrue("own jar excluded", probe.excludedFiles().contains(self));
        isTrue("server classes excluded too", probe.excludedFiles().size() == 2);
    }
}
