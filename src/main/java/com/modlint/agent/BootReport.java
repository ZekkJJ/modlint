// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.modlint.agent.collect.CgroupMemory;
import com.modlint.agent.collect.CpuInfo;
import com.modlint.agent.collect.LoadView;
import com.modlint.agent.collect.ModScanner;
import com.modlint.agent.collect.ModScanner.ModFile;
import com.modlint.agent.collect.PanelEnv;
import com.modlint.agent.collect.SystemSource;
import com.modlint.agent.collect.Text;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The once-per-start report: POST /v1/agent/boot. PRIVACY.md lists each field;
 * toJson() is the complete payload, nothing is added on the way out.
 */
public record BootReport(
        String serverVersion,
        int javaVersion,
        String cpuModel,
        Long cgroupRamMb,
        Long jvmXmxMb,
        boolean isManagedPanel,
        String panelLocation,
        List<ModFile> mods) {

    /** The API requires a server version; this is what it gets when the server does not say. */
    static final String UNKNOWN_VERSION = "unknown";
    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.+_-]+");
    private static final long MB = 1024L * 1024L;
    private static final long MAX_MB = 16L * 1024L * 1024L;

    public static BootReport collect(ServerProbe probe, SystemSource sys) {
        String cpu = sys.linux() ? CpuInfo.parse(sys.readFile().apply("/proc/cpuinfo")) : null;
        Long cgroup = sys.linux() ? CgroupMemory.limitMb(sys.readFile()) : null;
        PanelEnv panel = PanelEnv.read(sys.env());
        List<Path> files = ModScanner.select(probe.modFileCandidates(), probe.excludedFiles());
        return new BootReport(
                serverVersion(probe.serverVersion()),
                Math.max(8, Math.min(99, sys.javaFeatureVersion())),
                cpu,
                cgroup,
                heapMb(sys.maxHeapBytes().getAsLong()),
                panel.isManagedPanel(),
                panel.panelLocation(),
                ModScanner.describeAll(files, probe.loadView()));
    }

    /**
     * "2 enabled, 1 failed" for the console and /modlint status, counting each
     * file once as sent; null when no file has a known status.
     */
    public String loadSummary() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (ModFile m : mods) {
            if (seen.add(m.sha256()) && m.load() != null) counts.merge(m.load(), 1, Integer::sum);
        }
        if (counts.isEmpty()) return null;
        List<String> parts = new ArrayList<>();
        for (String value : LoadView.VALUES) {
            Integer n = counts.get(value);
            if (n != null) parts.add(n + " " + (value.equals(LoadView.NOT_LOADED) ? "not loaded" : value));
        }
        return String.join(", ", parts);
    }

    static String serverVersion(String raw) {
        String v = Text.clean(raw, 64);
        return v != null && VERSION.matcher(v).matches() ? v : UNKNOWN_VERSION;
    }

    /** Runtime.maxMemory() is Long.MAX_VALUE when the JVM has no limit: that is unknown, not huge. */
    static Long heapMb(long bytes) {
        if (bytes <= 0 || bytes == Long.MAX_VALUE) return null;
        long mb = bytes / MB;
        return mb >= 1 && mb <= MAX_MB ? mb : null;
    }

    /** Mods with the same SHA-256 are sent once. */
    public Map<String, Object> toJson() {
        List<Object> modList = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ModFile m : mods) {
            if (!seen.add(m.sha256())) continue;
            Map<String, Object> mod = new LinkedHashMap<>();
            mod.put("sha256", m.sha256());
            mod.put("id", m.id());
            mod.put("version", m.version());
            mod.put("load", m.load());
            modList.add(mod);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("serverVersion", serverVersion);
        out.put("javaVersion", javaVersion);
        out.put("cpuModel", cpuModel);
        out.put("cgroupRamMb", cgroupRamMb);
        out.put("jvmXmxMb", jvmXmxMb);
        out.put("isManagedPanel", isManagedPanel);
        out.put("panelLocation", panelLocation);
        out.put("mods", modList);
        return out;
    }
}
