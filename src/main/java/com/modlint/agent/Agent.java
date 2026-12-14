// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.modlint.agent.collect.SystemSource;
import com.modlint.agent.collect.Text;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * The agent's state and network work, free of Hytale types so it can be tested
 * on its own. Until the server is linked it creates no thread, no HTTP client
 * and no scheduled task.
 */
public final class Agent {
    public static final String VERSION = "0.2.0";
    public static final String USER_AGENT = "ModLintAgent/" + VERSION;
    static final long HEARTBEAT_PERIOD_SEC = 5 * 60;
    /** Lets the other plugins finish starting before the mod list is read. */
    static final long BOOT_DELAY_SEC = 15;
    /** The API deletes unclaimed servers a day after the claim code expires. */
    static final long UNCLAIMED_GRACE_SEC = 24 * 60 * 60;

    /** Result of one boot or heartbeat attempt, kept for /modlint status only. */
    public record Outcome(long at, boolean sent, String detail) {}

    public enum LinkStatus { LINKED, ALREADY_LINKED, IN_PROGRESS, RATE_LIMITED, FAILED }

    public record LinkResult(LinkStatus status, String claimUrl, Long claimExpiresAt, long retryAfterSec, String detail) {
        public static LinkResult of(LinkStatus status) {
            return new LinkResult(status, null, null, 0, null);
        }

        public static LinkResult failed(String detail) {
            return new LinkResult(LinkStatus.FAILED, null, null, 0, detail);
        }
    }

    /** plugins/ModLintAgent/config.json under the server's working directory. */
    // VERIFY: Hytale gives each plugin a data folder (PluginBase.getDataDirectory()); this
    // agent keeps a fixed path instead so admins find the token in one known place.
    public static Path defaultConfigFile() {
        return Path.of("plugins", "ModLintAgent", "config.json");
    }

    private final Path configFile;
    private final ServerProbe probe;
    private final SystemSource system;
    private final AgentLog log;
    private final LongSupplier clock;
    private final Function<URI, ApiClient> clients;

    private final Object lock = new Object();
    private AgentConfig config = AgentConfig.empty();
    private String configProblem;
    private boolean loaded;
    private ScheduledExecutorService executor;
    private ApiClient client;
    private ScheduledFuture<?> bootTask;
    private ScheduledFuture<?> heartbeatTask;
    private boolean linkInFlight;
    private boolean stopped;

    private volatile boolean tokenRejected;
    private volatile long nextHeartbeatAt;
    private volatile Outcome lastBoot;
    private volatile Outcome lastHeartbeat;
    private volatile BootReport lastBootReport;
    private volatile HeartbeatReport lastHeartbeatReport;
    private volatile long lastHeartbeatSentAt;
    private volatile UpdateNotice update;
    /** Versions already announced in this run: one console line per new version. */
    private final Set<String> announced = ConcurrentHashMap.newKeySet();

    public Agent(Path configFile, ServerProbe probe, SystemSource system, AgentLog log) {
        this(configFile, probe, system, log, () -> System.currentTimeMillis() / 1000, base -> new ApiClient(base, USER_AGENT));
    }

    Agent(Path configFile, ServerProbe probe, SystemSource system, AgentLog log, LongSupplier clock, Function<URI, ApiClient> clients) {
        this.configFile = configFile;
        this.probe = probe;
        this.system = system;
        this.log = log;
        this.clock = clock;
        this.clients = clients;
    }

    // ----- lifecycle -----

    /** Server start: read config.json; only a linked server schedules anything. */
    public void start() {
        synchronized (lock) {
            if (!loadConfig()) {
                log.warn("Could not read " + configFile.toAbsolutePath() + " (" + configProblem
                        + "). ModLint Agent stays off; /modlint link writes a new file.");
                return;
            }
            if (!config.isLinked()) {
                log.info("Run /modlint link to connect this server to ModLint.");
                return;
            }
            try {
                config.apiBase();
            } catch (IllegalArgumentException e) {
                configProblem = e.getMessage();
                log.warn("ModLint Agent stays off: " + configProblem + " in " + configFile.toAbsolutePath() + ".");
                return;
            }
            scheduleLinkedWork(BOOT_DELAY_SEC);
        }
    }

    /** Reads config.json. Caller holds the lock. Returns false when the file exists but cannot be used. */
    private boolean loadConfig() {
        loaded = true;
        try {
            config = AgentConfig.load(configFile);
            configProblem = null;
            return true;
        } catch (IOException e) {
            config = AgentConfig.empty();
            configProblem = e.getMessage();
            return false;
        }
    }

    /** A command can arrive before start(): read the file first so it never acts on defaults. */
    private void ensureLoaded() {
        if (!loaded) loadConfig();
    }

    /** Server shutdown: cancel everything and release the threads. */
    public void stop() {
        synchronized (lock) {
            stopped = true;
            releaseResources();
        }
    }

    // ----- commands -----

    public CompletableFuture<LinkResult> link() {
        synchronized (lock) {
            if (stopped) return CompletableFuture.completedFuture(LinkResult.failed("the server is shutting down"));
            ensureLoaded();
            if (config.isLinked()) return CompletableFuture.completedFuture(LinkResult.of(LinkStatus.ALREADY_LINKED));
            if (linkInFlight) return CompletableFuture.completedFuture(LinkResult.of(LinkStatus.IN_PROGRESS));
            try {
                config.apiBase();
            } catch (IllegalArgumentException e) {
                return CompletableFuture.completedFuture(LinkResult.failed(e.getMessage()));
            }
            linkInFlight = true;
            CompletableFuture<LinkResult> result = new CompletableFuture<>();
            try {
                ensureExecutor().execute(() -> {
                    LinkResult r;
                    try {
                        r = doLink();
                    } catch (RuntimeException | LinkageError e) {
                        r = LinkResult.failed("unexpected error (" + e.getClass().getSimpleName() + ")");
                    } finally {
                        synchronized (lock) {
                            linkInFlight = false;
                        }
                    }
                    result.complete(r);
                });
            } catch (RejectedExecutionException e) {
                linkInFlight = false;
                return CompletableFuture.completedFuture(LinkResult.failed("the server is shutting down"));
            }
            return result;
        }
    }

    /**
     * Stops all network work and deletes the token and server id from
     * config.json. Returns whether the server was linked.
     */
    public boolean unlink() throws IOException {
        synchronized (lock) {
            ensureLoaded();
            boolean wasLinked = config.isLinked();
            releaseResources();
            AgentConfig next = config.unlinked();
            next.save(configFile);
            config = next;
            configProblem = null;
            tokenRejected = false;
            lastBoot = null;
            lastHeartbeat = null;
            lastBootReport = null;
            lastHeartbeatReport = null;
            return wasLinked;
        }
    }

    public List<String> statusLines() {
        long now = clock.getAsLong();
        AgentConfig c;
        String problem;
        synchronized (lock) {
            ensureLoaded();
            c = config;
            problem = configProblem;
        }
        List<String> out = new ArrayList<>();
        out.add("ModLint Agent " + VERSION);
        if (problem != null) out.add("config.json problem: " + problem + ".");
        if (!c.isLinked()) {
            out.add("Not linked: nothing is sent. Run /modlint link to connect this server.");
            return out;
        }
        out.add("Linked as server " + c.serverId() + " (API " + apiLabel(c) + ").");
        if (c.claimUrl() != null && c.claimExpiresAt() != null) {
            long left = c.claimExpiresAt() - now;
            if (left > 0) {
                out.add("Claim link: " + c.claimUrl() + " (expires in " + duration(left) + ").");
            } else if (-left < UNCLAIMED_GRACE_SEC) {
                out.add("Claim link expired at " + clockTime(c.claimExpiresAt())
                        + " UTC. If you did not claim the server, run /modlint unlink, then /modlint link.");
            }
        }
        out.add("Token: saved in " + configFile + " (never shown).");
        if (tokenRejected) {
            out.add("ModLint rejected the token, so nothing is sent. Run /modlint unlink, then /modlint link.");
        }
        UpdateNotice u = update;
        if (u != null) out.add("Update: " + u.line(VERSION));
        out.add(describeBoot(now));
        out.add(describeHeartbeat(now));
        return out;
    }

    // ----- network work -----

    private LinkResult doLink() {
        ApiClient api = registerClient();
        if (api == null) return LinkResult.failed("the server is shutting down");
        ApiClient.Response r;
        try {
            r = api.register();
        } catch (IOException e) {
            return LinkResult.failed("could not reach ModLint (" + describe(e) + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LinkResult.failed("interrupted");
        }
        if (r.status() == 429) return new LinkResult(LinkStatus.RATE_LIMITED, null, null, r.retryAfterSec(), null);
        if (r.status() != 201 && r.status() != 200) return LinkResult.failed("ModLint answered HTTP " + r.status());

        Map<String, Object> body;
        try {
            body = Json.parseObject(r.body());
        } catch (IllegalArgumentException e) {
            return LinkResult.failed("ModLint sent an answer the agent does not understand");
        }
        String claimUrl = Json.string(body, "claimUrl");
        Long claimExpiresAt = Json.integer(body, "claimExpiresAt");
        String serverId = Json.string(body, "serverId");
        synchronized (lock) {
            if (stopped) return LinkResult.failed("the server is shutting down");
            AgentConfig next = config.linked(serverId, Json.string(body, "apiToken"), claimUrl, claimExpiresAt, clock.getAsLong());
            if (!next.isLinked()) return LinkResult.failed("ModLint sent an answer the agent does not understand");
            try {
                next.save(configFile);
            } catch (IOException e) {
                return LinkResult.failed("could not save " + configFile + " (" + e.getMessage() + ")");
            }
            config = next;
            configProblem = null;
            tokenRejected = false;
            lastBoot = null;
            lastHeartbeat = null;
            scheduleLinkedWork(0);
        }
        log.info("Linked to ModLint as server " + serverId + ".");
        if (claimUrl != null) log.info("Claim this server: " + claimUrl);
        return new LinkResult(LinkStatus.LINKED, claimUrl, claimExpiresAt, 0, null);
    }

    /** Collects and sends the boot report. Package-private so the harness can run it on demand. */
    Outcome bootNow() {
        AgentConfig c = config;
        if (!c.isLinked() || tokenRejected) return null;
        long now = clock.getAsLong();
        BootReport report = BootReport.collect(probe, system);
        ApiClient api = client(c);
        if (api == null) return null;
        Outcome outcome;
        try {
            ApiClient.Response r = api.boot(c.apiToken(), Json.write(report.toJson()));
            if (r.status() == 200) {
                lastBootReport = report;
                outcome = new Outcome(now, true, report.mods().size() + " mod files");
                String loads = report.loadSummary();
                log.info("Sent the boot report to ModLint (" + report.mods().size() + " mod files"
                        + (loads == null ? "" : ": " + loads) + ").");
                logCompatibility(r.body());
                noteUpdate(r.body());
            } else if (r.status() == 401) {
                onTokenRejected();
                outcome = new Outcome(now, false, "token rejected");
            } else {
                outcome = new Outcome(now, false, "HTTP " + r.status());
            }
        } catch (IOException e) {
            outcome = new Outcome(now, false, describe(e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            outcome = new Outcome(now, false, "interrupted");
        }
        if (!stillCurrent(c)) return outcome; // unlinked or stopping meanwhile: nothing to report
        if (!outcome.sent() && !tokenRejected) {
            log.warn("Could not send the boot report to ModLint (" + outcome.detail() + "). Heartbeats continue.");
        }
        lastBoot = outcome;
        return outcome;
    }

    /** Samples and sends one heartbeat. A failure is recorded for /modlint status and otherwise dropped. */
    Outcome heartbeatNow() {
        AgentConfig c = config;
        if (!c.isLinked() || tokenRejected) return null;
        long now = clock.getAsLong();
        nextHeartbeatAt = now + HEARTBEAT_PERIOD_SEC;
        HeartbeatReport.Sample sample = HeartbeatReport.collect(probe, system);
        Outcome outcome;
        if (sample.report() == null) {
            outcome = new Outcome(now, false, "skipped, " + sample.missing());
        } else {
            ApiClient api = client(c);
            if (api == null) return null;
            try {
                ApiClient.Response r = api.heartbeat(c.apiToken(), Json.write(sample.report().toJson()));
                if (r.status() == 202 || r.status() == 200) {
                    lastHeartbeatReport = sample.report();
                    lastHeartbeatSentAt = now;
                    noteUpdate(r.body());
                    outcome = new Outcome(now, true, null);
                } else if (r.status() == 401) {
                    onTokenRejected();
                    outcome = new Outcome(now, false, "token rejected");
                } else if (r.status() == 429) {
                    outcome = new Outcome(now, false, "rate limited");
                } else {
                    outcome = new Outcome(now, false, "HTTP " + r.status());
                }
            } catch (IOException e) {
                outcome = new Outcome(now, false, describe(e));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                outcome = new Outcome(now, false, "interrupted");
            }
        }
        if (!stillCurrent(c)) return outcome;
        lastHeartbeat = outcome;
        return outcome;
    }

    private void onTokenRejected() {
        synchronized (lock) {
            if (tokenRejected) return;
            tokenRejected = true;
            if (heartbeatTask != null) heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        log.warn("ModLint did not accept this server's token, so the agent stopped sending."
                + " That happens when the owner unlinked the server on the ModLint dashboard,"
                + " or when nobody claimed it within a day of the claim link expiring."
                + " Run /modlint unlink, then /modlint link to connect again.");
    }

    /** Records a newer release named by the API and announces each version once per run. */
    private void noteUpdate(String body) {
        UpdateNotice n = UpdateNotice.from(body, VERSION);
        if (n == null) return;
        update = n;
        if (announced.add(n.version())) log.info(n.line(VERSION));
    }

    /** The API returns a one-line compatibility summary once it has one; today it says "unavailable". */
    private void logCompatibility(String body) {
        try {
            Object compat = Json.parseObject(body).get("compatibility");
            if (compat instanceof Map<?, ?> m && m.get("summary") instanceof String s && !s.isBlank()) {
                String line = Text.clean(s, 200);
                if (line != null) log.info("ModLint: " + line);
            }
        } catch (IllegalArgumentException e) {
            // Not JSON: nothing to show.
        }
    }

    // ----- scheduling -----

    /** Caller holds the lock. */
    private void scheduleLinkedWork(long bootDelaySec) {
        ScheduledExecutorService ex = ensureExecutor();
        if (bootTask != null) bootTask.cancel(false);
        if (heartbeatTask != null) heartbeatTask.cancel(false);
        bootTask = ex.schedule(this::runBoot, bootDelaySec, TimeUnit.SECONDS);
        heartbeatTask = ex.scheduleAtFixedRate(this::runHeartbeat, HEARTBEAT_PERIOD_SEC, HEARTBEAT_PERIOD_SEC, TimeUnit.SECONDS);
        nextHeartbeatAt = clock.getAsLong() + HEARTBEAT_PERIOD_SEC;
    }

    /** A scheduled task that throws is never run again, so nothing may escape. */
    private void runBoot() {
        try {
            bootNow();
        } catch (RuntimeException | LinkageError e) {
            lastBoot = new Outcome(clock.getAsLong(), false, "error (" + e.getClass().getSimpleName() + ")");
        }
    }

    private void runHeartbeat() {
        try {
            heartbeatNow();
        } catch (RuntimeException | LinkageError e) {
            lastHeartbeat = new Outcome(clock.getAsLong(), false, "error (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Caller holds the lock. */
    private ScheduledExecutorService ensureExecutor() {
        if (executor == null) {
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ModLint-Agent");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });
        }
        return executor;
    }

    /**
     * The HTTP client for a send that began with config {@code c}, or null when
     * unlink or shutdown replaced that config meanwhile. Then the send is dropped,
     * so no client (and no thread) comes back after unlink released them.
     */
    private ApiClient client(AgentConfig c) {
        synchronized (lock) {
            if (superseded(c)) return null;
            if (client == null) client = clients.apply(c.apiBase());
            return client;
        }
    }

    /** The HTTP client for registering, which happens before there is a linked config. */
    private ApiClient registerClient() {
        synchronized (lock) {
            if (stopped) return null;
            if (client == null) client = clients.apply(config.apiBase());
            return client;
        }
    }

    /** Caller holds the lock or accepts a stale answer. */
    private boolean superseded(AgentConfig c) {
        return stopped || config != c || !c.isLinked();
    }

    private boolean stillCurrent(AgentConfig c) {
        synchronized (lock) {
            return !superseded(c);
        }
    }

    /** Caller holds the lock. */
    private void releaseResources() {
        if (bootTask != null) bootTask.cancel(false);
        if (heartbeatTask != null) heartbeatTask.cancel(false);
        bootTask = null;
        heartbeatTask = null;
        if (executor != null) executor.shutdownNow();
        executor = null;
        if (client != null) client.close();
        client = null;
    }

    /** For tests and the harness: whether any thread or HTTP client exists. */
    boolean hasNetworkResources() {
        synchronized (lock) {
            return executor != null || client != null;
        }
    }

    AgentConfig config() {
        synchronized (lock) {
            return config;
        }
    }

    Outcome lastBoot() {
        return lastBoot;
    }

    Outcome lastHeartbeat() {
        return lastHeartbeat;
    }

    // ----- text -----

    private String describeBoot(long now) {
        Outcome o = lastBoot;
        if (o == null) return "Boot report: not sent yet.";
        if (!o.sent()) return "Boot report: not sent " + ago(now, o.at()) + " (" + o.detail() + ").";
        BootReport b = lastBootReport;
        if (b == null) return "Boot report: sent " + ago(now, o.at()) + ".";
        StringBuilder s = new StringBuilder("Boot report: sent " + ago(now, o.at()) + ". CPU ");
        s.append(b.cpuModel() == null ? "unknown" : b.cpuModel());
        s.append(", memory limit ").append(b.cgroupRamMb() == null ? "none found" : b.cgroupRamMb() + " MB");
        s.append(", heap max ").append(b.jvmXmxMb() == null ? "unknown" : b.jvmXmxMb() + " MB");
        s.append(", Java ").append(b.javaVersion()).append(", server ").append(b.serverVersion());
        s.append(", panel ").append(b.isManagedPanel() ? "yes" : "no");
        if (b.panelLocation() != null) s.append(" (").append(b.panelLocation()).append(')');
        s.append(", ").append(b.mods().size()).append(" mod files");
        String loads = b.loadSummary();
        s.append(loads == null ? "." : " (" + loads + ").");
        return s.toString();
    }

    private String describeHeartbeat(long now) {
        String next = tokenRejected ? "" : " Next in " + duration(Math.max(0, nextHeartbeatAt - now)) + ".";
        Outcome o = lastHeartbeat;
        if (o == null) return "Heartbeat: not sent yet." + next;
        HeartbeatReport h = lastHeartbeatReport;
        String sent = h == null ? "" : "last sent " + ago(now, lastHeartbeatSentAt) + ": heap " + h.heapUsedMb() + " of "
                + h.heapMaxMb() + " MB, tick " + (h.msptP50() == null ? "time unknown" : "p50 " + h.msptP50() + " ms, p95 " + h.msptP95() + " ms")
                + ", " + (h.playerCount() == null ? "player count unknown" : h.playerCount() + " players") + ".";
        if (o.sent()) return "Heartbeat: " + (sent.isEmpty() ? "sent " + ago(now, o.at()) + "." : sent) + next;
        String dropped = "latest one not sent " + ago(now, o.at()) + " (" + o.detail() + ").";
        return "Heartbeat: " + (sent.isEmpty() ? dropped : sent + " The " + dropped) + next;
    }

    private static String apiLabel(AgentConfig c) {
        try {
            return c.apiBase().toString();
        } catch (IllegalArgumentException e) {
            return "invalid apiBaseUrl";
        }
    }

    static String describe(IOException e) {
        if (e instanceof HttpConnectTimeoutException) return "connection timed out";
        if (e instanceof HttpTimeoutException) return "timed out";
        if (e instanceof ConnectException) return "connection refused or unreachable";
        return e.getClass().getSimpleName();
    }

    static String duration(long seconds) {
        if (seconds < 90) return seconds + " s";
        if (seconds < 90 * 60) return (seconds + 30) / 60 + " min";
        return (seconds + 1800) / 3600 + " h";
    }

    private static String ago(long now, long at) {
        return duration(Math.max(0, now - at)) + " ago";
    }

    private static String clockTime(long epochSec) {
        return DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC).format(Instant.ofEpochSecond(epochSec));
    }
}
