// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.testkit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/** A local HTTP server standing in for the ModLint API in tests. */
public final class FakeApi implements AutoCloseable {
    public record Reply(int status, String body, Map<String, String> headers, long delayMs) {
        public static Reply json(int status, String body) {
            return new Reply(status, body, Map.of(), 0);
        }
    }

    /** What arrived: path, the headers that matter, and the body after gunzip. */
    public record Received(String path, String authorization, String contentEncoding, String userAgent, String body) {}

    public static final String SERVER_ID = "00000000-0000-4000-8000-000000000001";
    /** Obviously fake; shaped like a real token only so the format check passes. */
    public static final String TOKEN = "mlt_FAKE-TEST-TOKEN-" + "0".repeat(27);

    private final HttpServer server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    public final List<Received> received = new CopyOnWriteArrayList<>();

    public FakeApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
        reply("/v1/agent/register", Reply.json(201, """
                {"serverId":"%s","apiToken":"%s","claimCode":"TEST00",
                 "claimUrl":"https://www.modlint.com/claim/TEST00","claimExpiresAt":4102444800}"""
                .formatted(SERVER_ID, TOKEN)));
        reply("/v1/agent/boot", Reply.json(200, "{\"ok\":true,\"modCount\":0,\"compatibility\":{\"status\":\"unavailable\",\"summary\":null}}"));
        reply("/v1/agent/heartbeat", Reply.json(202, "{\"ok\":true,\"nextAfterSec\":240}"));
    }

    public URI base() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    public void reply(String path, Reply reply) {
        replies.put(path, reply);
    }

    public long count(String path) {
        return received.stream().filter(r -> r.path().equals(path)).count();
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            byte[] raw = ex.getRequestBody().readAllBytes();
            String encoding = ex.getRequestHeaders().getFirst("Content-Encoding");
            String body;
            if ("gzip".equals(encoding)) {
                try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                    body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            } else {
                body = new String(raw, StandardCharsets.UTF_8);
            }
            String path = ex.getRequestURI().getPath();
            received.add(new Received(path, ex.getRequestHeaders().getFirst("Authorization"), encoding,
                    ex.getRequestHeaders().getFirst("User-Agent"), body));
            Reply r = replies.getOrDefault(path, Reply.json(404, "{\"error\":\"not_found\"}"));
            if (r.delayMs() > 0) {
                try {
                    Thread.sleep(r.delayMs());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            r.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
            ex.getResponseHeaders().add("Content-Type", "application/json");
            byte[] out = r.body().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(r.status(), out.length == 0 ? -1 : out.length);
            if (out.length > 0) ex.getResponseBody().write(out);
        } catch (IOException e) {
            // Client gave up (timeout test): nothing to answer.
        }
    }

    @Override
    public void close() {
        server.stop(0);
        pool.shutdownNow();
    }
}
