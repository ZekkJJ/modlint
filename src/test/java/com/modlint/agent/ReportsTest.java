// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.modlint.agent.collect.LoadView;
import com.modlint.agent.collect.SystemSource;
import com.modlint.agent.testkit.TestJars;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds boot and heartbeat payloads for several machines, checks their shape
 * here, and writes them to build/schema-fixtures so tools/check-schemas.ts can
 * run them through the API's own Zod schemas.
 */
public class ReportsTest {
    /** A fake panel UUID; check-schemas.ts also fails if it appears in any fixture. */
    public static final String PANEL_UUID = "11111111-2222-3333-4444-555555555555";
    static final List<String> BOOT_KEYS = List.of("serverVersion", "javaVersion", "cpuModel", "cgroupRamMb", "jvmXmxMb", "isManagedPanel", "panelLocation", "mods");
    static final List<String> MOD_KEYS = List.of("sha256", "id", "version", "load");
    static final List<String> HEARTBEAT_KEYS = List.of("heapUsedMb", "heapMaxMb", "msptP50", "msptP95", "playerCount");

    public void testBootLinuxPanel() throws Exception {
        Path mods = Files.createTempDirectory("mods");
        FakeProbe probe = new FakeProbe();
        probe.mods.add(TestJars.write(mods.resolve("CoolMod.jar"), TestJars.manifest("Example", "CoolMod", "1.2.0")));
        probe.mods.add(TestJars.write(mods.resolve("NoManifest.jar"), null));
        probe.mods.add(TestJars.write(mods.resolve("TexturePack.zip"), "{\"Group\":\"Art\",\"Name\":\"Textures\",\"Version\":\"2026.1\"}"));
        Path self = TestJars.write(mods.resolve("ModLintAgent.jar"), null);
        probe.mods.add(self);
        probe.excluded.add(self);

        BootReport r = BootReport.collect(probe, FakeProbe.linuxPanel(PANEL_UUID));
        eq("AMD EPYC 7763 64-Core Processor", r.cpuModel());
        eq(8192L, r.cgroupRamMb());
        eq(6144L, r.jvmXmxMb());
        eq(true, r.isManagedPanel());
        eq("us-east", r.panelLocation());
        eq(25, r.javaVersion());
        eq("0.8.1", r.serverVersion());
        eq(3, r.mods().size());
        Map<String, Object> json = r.toJson();
        eq(BOOT_KEYS, List.copyOf(json.keySet()));
        String text = Json.write(json);
        isTrue("panel UUID must never be sent", !text.contains(PANEL_UUID));
        isTrue("file names stay local", !text.contains("CoolMod.jar"));
        for (Object mod : (List<?>) json.get("mods")) eq(MOD_KEYS, List.copyOf(((Map<?, ?>) mod).keySet()));
        isNull(r.mods().get(0).load()); // no load view: unknown, sent as null
        isNull(r.loadSummary());
        fixture("boot-linux-panel", text);
    }

    public void testBootLoadStates() throws Exception {
        Path mods = Files.createTempDirectory("mods");
        Path enabled = TestJars.write(mods.resolve("Enabled.jar"), TestJars.manifest("Lab", "Enabled", "1.0.0"));
        Path failed = TestJars.write(mods.resolve("FailsInSetup.jar"), TestJars.manifest("Lab", "FailsInSetup", "1.0.0"));
        Path off = TestJars.write(mods.resolve("Off.jar"), TestJars.manifest("Lab", "Off", "1.0.0"));
        Path broken = TestJars.write(mods.resolve("NoConstructor.jar"), TestJars.manifest("Lab", "NoConstructor", "1.0.0"));
        Path pack = TestJars.write(mods.resolve("Textures.zip"), "{\"Group\":\"Art\",\"Name\":\"Textures\",\"Version\":\"2026.1\"}");
        Path loose = TestJars.write(mods.resolve("Loose.zip"), null);
        FakeProbe probe = new FakeProbe();
        probe.mods.addAll(List.of(enabled, failed, off, broken, pack, loose));
        probe.load = new LoadView(
                Map.of(LoadView.normalize(enabled), "ENABLED", LoadView.normalize(failed), "FAILED"),
                Set.of(LoadView.normalize(pack)),
                Set.of("Lab:Off"));

        BootReport r = BootReport.collect(probe, FakeProbe.linuxPanel(PANEL_UUID));
        Map<String, String> loads = new java.util.HashMap<>();
        for (var m : r.mods()) loads.put(m.fileName(), m.load());
        eq("enabled", loads.get("Enabled.jar"));
        eq("failed", loads.get("FailsInSetup.jar"));
        eq("disabled", loads.get("Off.jar"));
        eq("not-loaded", loads.get("NoConstructor.jar"));
        eq("pack", loads.get("Textures.zip"));
        isNull(loads.get("Loose.zip"));
        eq("1 enabled, 1 failed, 1 disabled, 1 not loaded, 1 pack", r.loadSummary());

        Map<String, Object> json = r.toJson();
        for (Object mod : (List<?>) json.get("mods")) eq(MOD_KEYS, List.copyOf(((Map<?, ?>) mod).keySet()));
        String text = Json.write(json);
        isTrue("no class name is sent", !text.contains("com.example.Main"));
        isTrue("no file name is sent", !text.contains("NoConstructor.jar"));
        fixture("boot-load-states", text);
    }

    public void testBootWindowsBare() throws Exception {
        FakeProbe probe = new FakeProbe();
        probe.version = null;
        BootReport r = BootReport.collect(probe, FakeProbe.windowsBare());
        isNull(r.cpuModel());
        isNull(r.cgroupRamMb());
        isNull(r.jvmXmxMb());
        eq(false, r.isManagedPanel());
        isNull(r.panelLocation());
        eq("unknown", r.serverVersion());
        eq(0, r.mods().size());
        fixture("boot-windows-bare", Json.write(r.toJson()));
    }

    public void testBootArmCgroupV1Java27() throws Exception {
        FakeProbe probe = new FakeProbe();
        probe.version = "2026.01.24-6e2d4fc36";
        Map<String, String> files = Map.of(
                "/proc/cpuinfo", "CPU implementer\t: 0x41\nCPU part\t: 0xd0c\n",
                "/proc/self/cgroup", "5:memory:/pterodactyl/abc\n",
                "/sys/fs/cgroup/memory/memory.limit_in_bytes", String.valueOf(12L * 1024 * 1024 * 1024));
        SystemSource sys = new SystemSource(files::get, k -> null, true, 27, () -> 10L * 1024 * 1024 * 1024, () -> 0L);
        BootReport r = BootReport.collect(probe, sys);
        eq("Arm Neoverse-N1", r.cpuModel());
        eq(12288L, r.cgroupRamMb());
        eq(27, r.javaVersion());
        fixture("boot-arm-v1-java27", Json.write(r.toJson()));
    }

    public void testBootHostileStrings() throws Exception {
        Path mods = Files.createTempDirectory("mods");
        FakeProbe probe = new FakeProbe();
        probe.version = "0.9.0-pre.1.1 (build 7)"; // spaces are outside the API's pattern: becomes "unknown"
        probe.mods.add(TestJars.write(mods.resolve("u.jar"), "{\"Group\":\"Ünï\",\"Name\":\"Cödé\\u0000Mod\",\"Version\":\" 1.0 \\n beta \"}"));
        probe.mods.add(TestJars.write(mods.resolve("long.jar"), "{\"Name\":\"" + "n".repeat(200) + "\",\"Version\":\"" + "v".repeat(65) + "\"}"));
        Map<String, String> files = Map.of("/proc/cpuinfo", "model name\t: \u001b[31mEvil\tCPU\u0007   \n");
        Map<String, String> env = Map.of("P_SERVER_UUID", PANEL_UUID, "P_SERVER_LOCATION", "\"quoted\" \\ back\nslash");
        SystemSource sys = new SystemSource(files::get, env::get, true, 25, () -> 4L * 1024 * 1024 * 1024, () -> 1L);
        BootReport r = BootReport.collect(probe, sys);
        eq("unknown", r.serverVersion());
        eq("[31mEvil CPU", r.cpuModel());
        eq("\"quoted\" \\ back slash", r.panelLocation());
        eq("Ünï:Cödé Mod", r.mods().get(1).id());
        eq("1.0 beta", r.mods().get(1).version());
        isNull(r.mods().get(0).id());
        isNull(r.mods().get(0).version());
        fixture("boot-hostile-strings", Json.write(r.toJson()));
    }

    public void testHeartbeatNormal() throws Exception {
        HeartbeatReport.Sample s = HeartbeatReport.collect(new FakeProbe(), FakeProbe.linuxPanel(PANEL_UUID));
        HeartbeatReport h = s.report();
        eq(2048L, h.heapUsedMb());
        eq(6144L, h.heapMaxMb());
        eq(22.0, h.msptP50());
        eq(48.0, h.msptP95());
        eq(7, h.playerCount());
        eq(HEARTBEAT_KEYS, List.copyOf(h.toJson().keySet()));
        fixture("heartbeat-normal", Json.write(h.toJson()));
    }

    public void testHeartbeatIdleAndExtreme() throws Exception {
        FakeProbe idle = new FakeProbe();
        idle.players = 0;
        idle.ticks = new long[] {1_234L};
        fixture("heartbeat-idle", Json.write(HeartbeatReport.collect(idle, FakeProbe.linuxPanel(PANEL_UUID)).report().toJson()));

        FakeProbe extreme = new FakeProbe();
        extreme.players = 250_000;
        extreme.ticks = new long[] {Long.MAX_VALUE};
        HeartbeatReport h = HeartbeatReport.collect(extreme, FakeProbe.linuxPanel(PANEL_UUID)).report();
        eq(100_000, h.playerCount());
        eq(600_000.0, h.msptP95());
        fixture("heartbeat-extreme", Json.write(h.toJson()));
    }

    public void testHeartbeatSendsNullForUnknowns() throws Exception {
        FakeProbe unknown = new FakeProbe();
        unknown.ticks = null;
        unknown.players = null;
        HeartbeatReport.Sample s = HeartbeatReport.collect(unknown, FakeProbe.linuxPanel(PANEL_UUID));
        isNull(s.missing());
        HeartbeatReport h = s.report();
        isNull(h.msptP50());
        isNull(h.msptP95());
        isNull(h.playerCount());
        eq(HEARTBEAT_KEYS, List.copyOf(h.toJson().keySet()));
        String text = Json.write(h.toJson());
        isTrue("unknowns are written as null", text.contains("\"msptP50\":null") && text.contains("\"playerCount\":null"));
        fixture("heartbeat-unknowns", text);

        FakeProbe negative = new FakeProbe();
        negative.players = -3;
        negative.ticks = new long[0];
        HeartbeatReport n = HeartbeatReport.collect(negative, FakeProbe.linuxPanel(PANEL_UUID)).report();
        isNull(n.playerCount());
        isNull(n.msptP50());
    }

    public void testHeartbeatSkippedOnlyWhenHeapIsUnknown() {
        HeartbeatReport.Sample s = HeartbeatReport.collect(new FakeProbe(), FakeProbe.windowsBare());
        isNull(s.report());
        eq("heap limit unknown", s.missing());
    }

    public void testServerVersionPattern() {
        eq("0.8.1", BootReport.serverVersion(" 0.8.1 "));
        eq("0.9.0-pre.1.1", BootReport.serverVersion("0.9.0-pre.1.1"));
        eq("unknown", BootReport.serverVersion("1.0;drop"));
        eq("unknown", BootReport.serverVersion(""));
    }

    static void fixture(String name, String json) throws IOException {
        String dir = System.getProperty("modlint.test.fixtures");
        if (dir == null) return;
        Path out = Path.of(dir);
        Files.createDirectories(out);
        Files.writeString(out.resolve(name + ".json"), json + "\n");
    }
}
