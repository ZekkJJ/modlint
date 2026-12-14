// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.modlint.agent.Agent.LinkStatus;
import com.modlint.agent.collect.LoadView;
import com.modlint.agent.testkit.FakeApi;
import com.modlint.agent.testkit.FakeApi.Reply;
import com.modlint.agent.testkit.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

public class AgentTest {
    static final class RecordingLog implements AgentLog {
        final List<String> lines = new CopyOnWriteArrayList<>();
        @Override public void info(String message) { lines.add("INFO " + message); }
        @Override public void warn(String message) { lines.add("WARN " + message); }
    }

    private Path configFile;
    private final RecordingLog log = new RecordingLog();
    private final FakeProbe probe = new FakeProbe();

    private Agent agent(FakeApi api) throws Exception {
        return agent(api, probe);
    }

    private Agent agent(FakeApi api, FakeProbe server) throws Exception {
        configFile = Files.createTempDirectory("agent").resolve("plugins/ModLintAgent/config.json");
        new AgentConfig(api.base().toString(), null, null, null, null, null).save(configFile);
        return new Agent(configFile, server, FakeProbe.linuxPanel(ReportsTest.PANEL_UUID), log);
    }

    private static void waitFor(String what, java.util.function.BooleanSupplier done) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > until) throw new AssertionError("timed out waiting for " + what);
            Thread.sleep(20);
        }
    }

    public void testUnlinkedServerDoesNothingOnTheNetwork() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            a.start();
            eq(List.of("INFO Run /modlint link to connect this server to ModLint."), log.lines);
            eq("no thread or HTTP client before link", false, a.hasNetworkResources());
            isNull(a.heartbeatNow());
            isNull(a.bootNow());
            eq(0, api.received.size());
            isTrue("status says nothing is sent", String.join("\n", a.statusLines()).contains("Not linked: nothing is sent"));
            a.stop();
        }
    }

    public void testLinkSavesTokenThenBootsAndBeats() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            a.start();
            Agent.LinkResult r = a.link().get(10, TimeUnit.SECONDS);
            eq(LinkStatus.LINKED, r.status());
            eq("https://www.modlint.com/claim/TEST00", r.claimUrl());

            AgentConfig saved = AgentConfig.load(configFile);
            eq(true, saved.isLinked());
            eq(FakeApi.SERVER_ID, saved.serverId());
            eq(api.base().toString(), saved.apiBaseUrl());

            waitFor("boot report", () -> api.count("/v1/agent/boot") == 1);
            FakeApi.Received boot = api.received.stream().filter(x -> x.path().equals("/v1/agent/boot")).findFirst().orElseThrow();
            eq("Bearer " + FakeApi.TOKEN, boot.authorization());
            eq("gzip", boot.contentEncoding());
            Map<String, Object> body = Json.parseObject(boot.body());
            eq(ReportsTest.BOOT_KEYS, List.copyOf(body.keySet()));
            isTrue("panel UUID never sent", !boot.body().contains(ReportsTest.PANEL_UUID));

            Agent.Outcome hb = a.heartbeatNow();
            eq(true, hb.sent());
            eq(ReportsTest.HEARTBEAT_KEYS, List.copyOf(Json.parseObject(api.received.get(api.received.size() - 1).body()).keySet()));

            String status = String.join("\n", a.statusLines());
            isTrue("status shows the claim link", status.contains("Claim link: https://www.modlint.com/claim/TEST00"));
            isTrue("status never shows the token", !status.contains(FakeApi.TOKEN));
            isTrue("logs never show the token", log.lines.stream().noneMatch(l -> l.contains(FakeApi.TOKEN)));
            a.stop();
            eq(false, a.hasNetworkResources());
        }
    }

    public void testFailedHeartbeatIsDroppedSilently() throws Exception {
        FakeApi api = new FakeApi();
        {
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            waitFor("boot report", () -> a.lastBoot() != null);
            int logged = log.lines.size();
            api.reply("/v1/agent/heartbeat", Reply.json(500, "{}"));
            eq(false, a.heartbeatNow().sent());
            api.reply("/v1/agent/heartbeat", new Reply(429, "{}", Map.of("Retry-After", "60"), 0));
            eq("rate limited", a.heartbeatNow().detail());
            api.close();
            eq(false, a.heartbeatNow().sent()); // connection refused
            eq("nothing logged for dropped heartbeats", logged, log.lines.size());
            isTrue("no retry loop", api.count("/v1/agent/heartbeat") == 2);
            a.stop();
        }
    }

    public void testNewerReleaseIsAnnouncedOncePerVersion() throws Exception {
        try (FakeApi api = new FakeApi()) {
            String tag = "https://github.com/ZekkJJ/modlint/releases/tag/v";
            api.reply("/v1/agent/boot", Reply.json(200, "{\"ok\":true,\"latestAgent\":{\"version\":\"9.0.0\",\"url\":\"" + tag + "9.0.0\"}}"));
            api.reply("/v1/agent/heartbeat", Reply.json(202, "{\"ok\":true,\"latestAgent\":{\"version\":\"9.0.0\",\"url\":\"" + tag + "9.0.0\"}}"));
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            waitFor("boot report", () -> a.lastBoot() != null);
            a.heartbeatNow();
            a.heartbeatNow();
            eq(1L, log.lines.stream().filter(l -> l.startsWith("INFO ModLint Agent 9.0.0 is available")).count());
            isTrue("status shows the update", String.join("\n", a.statusLines()).contains("Update: ModLint Agent 9.0.0 is available (this server runs "
                    + Agent.VERSION + "): " + tag + "9.0.0"));

            api.reply("/v1/agent/heartbeat", Reply.json(202, "{\"ok\":true,\"latestAgent\":{\"version\":\"9.0.1\",\"url\":\"https://example.com/x\"}}"));
            a.heartbeatNow();
            a.heartbeatNow();
            eq(1L, log.lines.stream().filter(l -> l.equals("INFO ModLint Agent 9.0.1 is available (this server runs " + Agent.VERSION + ").")).count());
            isTrue("only the agent API was contacted", api.received.stream().allMatch(x -> x.path().startsWith("/v1/agent/")));
            a.stop();
        }
    }

    public void testBootReportNamesLoadStates() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Path mods = Files.createTempDirectory("mods");
            Path on = TestJars.write(mods.resolve("On.jar"), TestJars.manifest("Lab", "On", "1.0.0"));
            Path broken = TestJars.write(mods.resolve("Broken.jar"), TestJars.manifest("Lab", "Broken", "1.0.0"));
            probe.mods.addAll(List.of(on, broken));
            probe.load = new LoadView(Map.of(LoadView.normalize(on), "ENABLED"), null, null);
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            waitFor("boot report", () -> a.lastBoot() != null);
            isTrue("console names the states", log.lines.contains("INFO Sent the boot report to ModLint (2 mod files: 1 enabled, 1 not loaded)."));
            isTrue("status names them too", String.join("\n", a.statusLines()).contains(", 2 mod files (1 enabled, 1 not loaded)."));
            FakeApi.Received boot = api.received.stream().filter(x -> x.path().equals("/v1/agent/boot")).findFirst().orElseThrow();
            List<Object> sent = new java.util.ArrayList<>();
            for (Object mod : (List<?>) Json.parseObject(boot.body()).get("mods")) sent.add(((Map<?, ?>) mod).get("load"));
            eq(List.of("not-loaded", "enabled"), sent); // sorted by file name: Broken.jar, On.jar
            a.stop();
        }
    }

    public void testUnlinkDuringBootLeavesNothingBehind() throws Exception {
        try (FakeApi api = new FakeApi()) {
            java.util.concurrent.CountDownLatch collecting = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            FakeProbe slow = new FakeProbe() {
                @Override public java.util.Collection<Path> modFileCandidates() {
                    collecting.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return mods;
                }
            };
            Agent a = agent(api, slow);
            a.link().get(10, TimeUnit.SECONDS);
            isTrue("boot report is being collected", collecting.await(10, TimeUnit.SECONDS));
            eq(true, a.unlink());
            release.countDown();
            waitFor("agent thread to end", () -> Thread.getAllStackTraces().keySet().stream()
                    .noneMatch(t -> t.isAlive() && t.getName().equals("ModLint-Agent")));
            eq("no HTTP client comes back after unlink", false, a.hasNetworkResources());
            eq(0L, api.count("/v1/agent/boot"));
            isNull(a.lastBoot());
        }
    }

    public void testRejectedTokenStopsSendingAndLogsOnce() throws Exception {
        try (FakeApi api = new FakeApi()) {
            api.reply("/v1/agent/boot", Reply.json(401, "{\"error\":\"unauthenticated\"}"));
            api.reply("/v1/agent/heartbeat", Reply.json(401, "{\"error\":\"unauthenticated\"}"));
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            waitFor("boot attempt", () -> a.lastBoot() != null);
            eq("token rejected", a.lastBoot().detail());
            isNull(a.heartbeatNow());
            eq(1L, log.lines.stream().filter(l -> l.startsWith("WARN ModLint did not accept")).count());
            eq(0L, api.count("/v1/agent/heartbeat"));
            a.stop();
        }
    }

    public void testUnlinkDeletesTokenAndStops() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            eq(true, a.unlink());
            eq(false, a.hasNetworkResources());
            String file = Files.readString(configFile);
            isTrue("token deleted", !file.contains(FakeApi.TOKEN) && !file.contains("serverId"));
            isTrue("API override kept", file.contains(api.base().toString()));
            isNull(a.heartbeatNow());
            eq(false, a.unlink());
        }
    }

    public void testSecondLinkIsRefused() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            a.link().get(10, TimeUnit.SECONDS);
            eq(LinkStatus.ALREADY_LINKED, a.link().get(10, TimeUnit.SECONDS).status());
            eq(1L, api.count("/v1/agent/register"));
            a.stop();
        }
    }

    public void testRateLimitedLinkSavesNothing() throws Exception {
        try (FakeApi api = new FakeApi()) {
            api.reply("/v1/agent/register", new Reply(429, "{\"error\":\"rate_limited\"}", Map.of("Retry-After", "1800"), 0));
            Agent a = agent(api);
            Agent.LinkResult r = a.link().get(10, TimeUnit.SECONDS);
            eq(LinkStatus.RATE_LIMITED, r.status());
            eq(1800L, r.retryAfterSec());
            eq(false, AgentConfig.load(configFile).isLinked());
            a.stop();
        }
    }

    public void testUnreachableApiSavesNothing() throws Exception {
        FakeApi api = new FakeApi();
        Agent a = agent(api);
        api.close();
        Agent.LinkResult r = a.link().get(15, TimeUnit.SECONDS);
        eq(LinkStatus.FAILED, r.status());
        isTrue("explains: " + r.detail(), r.detail().startsWith("could not reach ModLint"));
        eq(false, AgentConfig.load(configFile).isLinked());
        a.stop();
    }

    public void testBrokenConfigIsLeftAloneOnStart() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            Files.writeString(configFile, "{broken");
            a.start();
            eq("{broken", Files.readString(configFile));
            eq(false, a.hasNetworkResources());
            isTrue("warned", log.lines.get(0).startsWith("WARN Could not read"));
        }
    }

    public void testLinkedStartSchedulesBootAfterDelay() throws Exception {
        try (FakeApi api = new FakeApi()) {
            Agent a = agent(api);
            new AgentConfig(api.base().toString(), FakeApi.SERVER_ID, FakeApi.TOKEN, null, null, 1L).save(configFile);
            a.start();
            eq(true, a.hasNetworkResources());
            Thread.sleep(300);
            eq("boot waits for the server to finish starting", 0L, api.count("/v1/agent/boot"));
            a.stop();
            eq(false, a.hasNetworkResources());
        }
    }
}
