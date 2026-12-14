// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.HytaleServerConfig;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.config.ModConfig;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.plugin.PluginState;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import com.modlint.agent.collect.LoadView;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    static final class FakePlugin extends JavaPlugin {
        FakePlugin(Path file, PluginState state) {
            super(null);
            harnessSetFile(file);
            harnessSetState(state);
        }
    }

    private static ModConfig enabled(Boolean on) {
        ModConfig c = new ModConfig();
        c.setEnabled(on);
        return c;
    }

    public void testLoadViewFromTheServer() throws Exception {
        Path dir = Files.createTempDirectory("mods");
        Path a = Files.writeString(dir.resolve("a.jar"), "a");
        Path b = Files.writeString(dir.resolve("b.jar"), "b");
        Path pack = Files.writeString(dir.resolve("pack.zip"), "p");
        try {
            PluginManager.HARNESS_PLUGINS.add(new FakePlugin(a, PluginState.ENABLED));
            PluginManager.HARNESS_PLUGINS.add(new FakePlugin(b, PluginState.ENABLED));
            PluginManager.HARNESS_PLUGINS.add(new FakePlugin(dir.resolve(".").resolve("b.jar"), PluginState.FAILED));
            PluginManager.HARNESS_PLUGINS.add(new FakePlugin(null, PluginState.ENABLED)); // a core plugin without a jar
            AssetModule.harnessInstall(List.of(new AssetPack("Art:Pack", pack), new AssetPack("Base", null)));
            Map<Object, ModConfig> config = new LinkedHashMap<>();
            config.put(new PluginIdentifier("Lab", "Off"), enabled(false));
            config.put("Lab:AlsoOff", enabled(false));
            config.put(new PluginIdentifier(null, "NoGroup"), enabled(false));
            config.put(new PluginIdentifier("Lab", "On"), enabled(true));
            config.put(new PluginIdentifier("Lab", "Unset"), enabled(null));
            HytaleServer.harnessInstall(new HytaleServerConfig(config));

            LoadView v = new HytaleProbe(null).loadView();
            eq("ENABLED", v.pluginStates().get(LoadView.normalize(a)));
            eq("FAILED", v.pluginStates().get(LoadView.normalize(b))); // two plugins in one jar: the failure wins
            eq(2, v.pluginStates().size());
            eq(Set.of(LoadView.normalize(pack)), v.packLocations());
            eq(Set.of("Lab:Off", "Lab:AlsoOff", "NoGroup"), v.disabledIds());
        } finally {
            PluginManager.HARNESS_PLUGINS.clear();
            AssetModule.harnessInstall(null);
            HytaleServer.harnessInstall(null);
        }
    }

    public void testLoadViewPartsUnknownWhenTheServerHasNone() {
        LoadView v = new HytaleProbe(null).loadView();
        eq(Map.of(), v.pluginStates()); // the plugin list is there, just empty
        isNull(v.packLocations());
        isNull(v.disabledIds());
    }

    public void testModIdFromConfigKey() {
        eq("Lab:Off", HytaleProbe.modId(new PluginIdentifier("Lab", "Off")));
        eq("Solo", HytaleProbe.modId(new PluginIdentifier(" ", "Solo")));
        isNull(HytaleProbe.modId(new PluginIdentifier("Lab", null)));
        eq("Lab:Text", HytaleProbe.modId(" Lab:Text "));
        isNull(HytaleProbe.modId(42));
        isNull(HytaleProbe.modId(null));
    }
}
