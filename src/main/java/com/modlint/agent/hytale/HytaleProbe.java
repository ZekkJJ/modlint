// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.common.util.java.ManifestUtil;
import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.HytaleServerConfig;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.config.ModConfig;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import com.modlint.agent.ServerProbe;
import com.modlint.agent.collect.LoadView;
import com.modlint.agent.collect.ModScanner;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;

/**
 * Every Hytale API call the agent makes, in one place. The server API is not
 * documented; the signatures come from the API index of server 0.8.1 and
 * 0.9.0-pre.1.1, where they are identical. Each call is guarded, so a changed
 * API makes that value unknown instead of breaking the server.
 */
public final class HytaleProbe implements ServerProbe {
    /** Heartbeats summarize the last five minutes of ticks. */
    static final long WINDOW_NANOS = 5L * 60L * 1_000_000_000L;

    private final Path selfJar;

    public HytaleProbe(Path selfJar) {
        this.selfJar = selfJar;
    }

    @Override
    public String serverVersion() {
        try {
            // VERIFY: ManifestUtil.getVersion() returns the build string ("0.8.1" or the
            // older "2026.01.24-6e2d4fc36" form) read from the server jar's manifest.
            String v = ManifestUtil.getVersion();
            if (v != null && !v.isBlank()) return v;
            v = ManifestUtil.getImplementationVersion();
            if (v != null && !v.isBlank()) return v;
        } catch (RuntimeException | LinkageError e) {
            // Fall through to the plain-Java manifest lookup.
        }
        Package p = PluginManager.class.getPackage();
        return p == null ? null : p.getImplementationVersion();
    }

    @Override
    public Integer playerCount() {
        try {
            // VERIFY: Universe.get().getPlayerCount() counts players on the whole server, all worlds.
            Universe universe = Universe.get();
            return universe == null ? null : universe.getPlayerCount();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    @Override
    public long[] recentTickLengthsNanos() {
        try {
            Universe universe = Universe.get();
            if (universe == null) return null;
            Map<?, ?> worlds = universe.getWorlds();
            if (worlds == null || worlds.isEmpty()) return null;
            LongStream.Builder all = LongStream.builder();
            // VERIFY: World extends TickingThread (index: yes); each world ticks on its own thread.
            for (Object world : new ArrayList<>(worlds.values())) {
                if (!(world instanceof TickingThread ticking)) continue;
                // VERIFY: getBufferedTickLengthMetricSet() records each tick's length in
                // nanoseconds (TickingThread works in nanos: NANOS_IN_ONE_MILLI, getTickStepNanos()),
                // getPeriodsNanos() lists the windows it keeps and getValues(i) returns the samples
                // of window i. Reading it copies arrays and never waits on the world thread.
                HistoricMetric metric = ticking.getBufferedTickLengthMetricSet();
                if (metric == null) continue;
                long[] periods = metric.getPeriodsNanos();
                if (periods == null || periods.length == 0) continue;
                long[] values = metric.getValues(pickPeriod(periods, WINDOW_NANOS));
                if (values != null) for (long v : values) all.add(v);
            }
            long[] out = all.build().toArray();
            return out.length == 0 ? null : out;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The shortest window that covers {@code window}, or the longest one there is. */
    static int pickPeriod(long[] periods, long window) {
        int best = -1;
        int longest = 0;
        for (int i = 0; i < periods.length; i++) {
            if (periods[i] > periods[longest]) longest = i;
            if (periods[i] >= window && (best < 0 || periods[i] < periods[best])) best = i;
        }
        return best >= 0 ? best : longest;
    }

    @Override
    public Collection<Path> modFileCandidates() {
        List<Path> out = new ArrayList<>();
        Path modsDir = null;
        try {
            // VERIFY: PluginManager.MODS_PATH is the server's mods/ folder.
            modsDir = PluginManager.MODS_PATH;
        } catch (RuntimeException | LinkageError e) {
            // Use the default below.
        }
        out.addAll(ModScanner.listArchives(modsDir != null ? modsDir : Path.of("mods")));
        try {
            // VERIFY: getPlugins() lists loaded plugins and JavaPlugin.getFile() is the jar each
            // came from, which catches plugins loaded from outside mods/.
            PluginManager manager = PluginManager.get();
            if (manager != null) {
                for (Object plugin : new ArrayList<>(manager.getPlugins())) {
                    if (plugin instanceof JavaPlugin java) {
                        Path file = java.getFile();
                        if (file != null) out.add(file);
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // The mods folder alone is still a useful answer.
        }
        return out;
    }

    @Override
    public Collection<Path> excludedFiles() {
        List<Path> out = new ArrayList<>(2);
        if (selfJar != null) out.add(selfJar);
        Path serverJar = codeSource(PluginManager.class);
        if (serverJar != null) out.add(serverJar);
        return out;
    }

    @Override
    public LoadView loadView() {
        return new LoadView(pluginStates(), packLocations(), disabledModIds());
    }

    /** Each plugin jar with its plugin's state name, or null when the plugin list can't be read. */
    static Map<Path, String> pluginStates() {
        try {
            PluginManager manager = PluginManager.get();
            if (manager == null) return null;
            Map<Path, String> out = new HashMap<>();
            // VERIFY: getPlugins() keeps plugins that failed in setup or start, with state
            // FAILED; a plugin that failed to load is not in the list at all.
            for (Object plugin : new ArrayList<>(manager.getPlugins())) {
                if (!(plugin instanceof JavaPlugin java)) continue;
                Path file = java.getFile();
                if (file == null) continue;
                PluginBase base = java;
                Enum<?> state = base.getState();
                out.merge(LoadView.normalize(file), state == null ? "UNKNOWN" : state.name(), LoadView::worse);
            }
            return out;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Where each registered asset pack lives on disk, or null when the asset module can't be read. */
    static Set<Path> packLocations() {
        try {
            AssetModule module = AssetModule.get();
            if (module == null) return null;
            Set<Path> out = new HashSet<>();
            // VERIFY: getPackLocation() is the pack's jar, zip or folder on the normal file
            // system; getRoot() would be the inside of the archive.
            for (Object item : new ArrayList<>(module.getAssetPacks())) {
                if (!(item instanceof AssetPack pack)) continue;
                Path location = pack.getPackLocation();
                if (location != null && location.getFileSystem() == FileSystems.getDefault()) {
                    out.add(LoadView.normalize(location));
                }
            }
            return out;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** "Group:Name" of every mod the server config turns off, or null when the config can't be read. */
    static Set<String> disabledModIds() {
        try {
            HytaleServer server = HytaleServer.get();
            HytaleServerConfig config = server == null ? null : server.getConfig();
            if (config == null) return null;
            Map<?, ?> mods = config.getModConfig();
            if (mods == null) return Set.of();
            Set<String> out = new HashSet<>();
            // VERIFY: getModConfig() is keyed by PluginIdentifier (or its "Group:Name" text),
            // and getEnabled() is FALSE for a mod switched off in the server config.
            for (Map.Entry<?, ?> entry : new ArrayList<>(mods.entrySet())) {
                if (!(entry.getValue() instanceof ModConfig mod) || !Boolean.FALSE.equals(mod.getEnabled())) continue;
                String id = modId(entry.getKey());
                if (id != null) out.add(id);
            }
            return out;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The "Group:Name" form ModScanner gives a manifest, from a config key. */
    static String modId(Object key) {
        if (key instanceof PluginIdentifier id) {
            String name = id.getName();
            if (name == null || name.isBlank()) return null;
            String group = id.getGroup();
            return group == null || group.isBlank() ? name : group + ":" + name;
        }
        return key instanceof String text && !text.isBlank() ? text.strip() : null;
    }

    /** The jar a class was loaded from, or null. Plain Java, no Hytale API. */
    public static Path codeSource(Class<?> type) {
        try {
            CodeSource source = type.getProtectionDomain().getCodeSource();
            return source == null || source.getLocation() == null ? null : Path.of(source.getLocation().toURI());
        } catch (Exception e) {
            return null;
        }
    }
}
