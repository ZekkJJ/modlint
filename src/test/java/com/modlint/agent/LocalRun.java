// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import com.modlint.agent.hytale.ModLintAgentPlugin;
import com.modlint.agent.testkit.TestJars;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Plays the game server: loads the plugin class from the built jar, calls its
 * lifecycle the way Hytale would, runs /modlint from the console, and lets it
 * talk to a real ModLint API. Started by "java tools/Build.java localrun" in
 * build/localrun/server, whose config.json points at the local API.
 */
public final class LocalRun {
    static final long SEC = 1_000_000_000L;

    static final class Console implements CommandSender {
        @Override public void sendMessage(Message message) { System.out.println("  console> " + message); }
        @Override public boolean hasPermission(String permission) { return true; }
        @Override public String getUsername() { return "CONSOLE"; }
        @Override public UUID getUuid() { return null; }
    }

    static final class World extends TickingThread {
        World(HistoricMetric m) { super(m); }
    }

    public static void main(String[] args) throws Exception {
        TestJars.write(Path.of("mods/CoolMod-1.2.0.jar"), TestJars.manifest("Example", "CoolMod", "1.2.0"));
        TestJars.write(Path.of("mods/QoL-Tweaks.jar"), TestJars.manifest("Tweaks", "QoL", "0.4.2"));
        TestJars.write(Path.of("mods/MedievalPack.zip"), "{\"Group\":\"Art\",\"Name\":\"MedievalPack\",\"Version\":\"3.0.0\"}");
        long[] periods = {10 * SEC, 60 * SEC, 300 * SEC};
        Map<String, Object> worlds = new LinkedHashMap<>();
        worlds.put("default", new World(new HistoricMetric(periods, new long[][] {{}, {}, {18_000_000L, 21_000_000L, 24_000_000L, 51_000_000L}})));
        worlds.put("dungeon", new World(new HistoricMetric(periods, new long[][] {{}, {}, {9_000_000L, 11_000_000L}})));
        Universe.harnessInstall(4, worlds);

        System.out.println("== server start (unlinked)");
        ModLintAgentPlugin plugin = new ModLintAgentPlugin(new JavaPluginInit());
        lifecycle(plugin, "setup");
        lifecycle(plugin, "start");
        Agent agent = plugin.agent();
        check(!agent.hasNetworkResources(), "an unlinked server starts no thread and no HTTP client");
        AbstractCommand root = plugin.getCommandRegistry().registered.get(0);
        check(root.getName().equals("modlint"), "/modlint is registered");
        run(root, "status");

        System.out.println("== /modlint link");
        run(root, "link");
        AgentConfig config = agent.config();
        check(config.isLinked(), "token and server id saved to " + Path.of("plugins/ModLintAgent/config.json").toAbsolutePath());
        String file = Files.readString(Path.of("plugins/ModLintAgent/config.json"));
        check(file.contains(config.serverId()) && file.contains("apiToken"), "config.json holds the link");

        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (agent.lastBoot() == null && System.nanoTime() < until) Thread.sleep(50);
        check(agent.lastBoot() != null && agent.lastBoot().sent(), "boot report accepted: " + agent.lastBoot());

        System.out.println("== heartbeat");
        Agent.Outcome first = agent.heartbeatNow();
        check(first.sent(), "heartbeat accepted: " + first);
        Agent.Outcome second = agent.heartbeatNow();
        check(!second.sent() && "rate limited".equals(second.detail()), "a second heartbeat inside 4 minutes is refused and dropped: " + second);
        run(root, "status");

        Files.writeString(Path.of("../localrun-result.json"),
                "{\"serverId\":\"" + config.serverId() + "\",\"claimUrl\":\"" + config.claimUrl() + "\"}\n");

        System.out.println("== /modlint unlink");
        run(root, "unlink");
        check(!agent.config().isLinked(), "unlinked");
        check(!Files.readString(Path.of("plugins/ModLintAgent/config.json")).contains("apiToken"), "token deleted from config.json");
        check(!agent.hasNetworkResources(), "no thread or HTTP client left after unlink");
        run(root, "status");
        lifecycle(plugin, "shutdown");
        System.out.println("LOCAL RUN PASSED");
    }

    static void run(AbstractCommand root, String sub) throws Exception {
        System.out.println("> /modlint " + sub);
        AbstractCommand cmd = root.getSubCommands().get(sub);
        cmd.harnessRun(new CommandContext(cmd, new Console(), "modlint " + sub)).get(30, TimeUnit.SECONDS);
    }

    /** Hytale calls these protected methods itself; the harness has to reach in. */
    static void lifecycle(ModLintAgentPlugin plugin, String name) throws Exception {
        Method m = ModLintAgentPlugin.class.getDeclaredMethod(name);
        m.setAccessible(true);
        m.invoke(plugin);
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "  PASS " : "  FAIL ") + what);
        if (!ok) System.exit(1);
    }
}
