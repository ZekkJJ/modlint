// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import com.hypixel.hytale.common.util.java.ManifestUtil;
import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import com.modlint.agent.ServerProbe;
import com.modlint.agent.collect.ModScanner;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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
