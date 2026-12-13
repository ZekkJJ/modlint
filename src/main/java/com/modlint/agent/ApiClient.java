// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.zip.GZIPOutputStream;

/**
 * The three agent routes of the ModLint API, over java.net.http only. Bodies
 * are gzipped JSON. Redirects are never followed, so the token is only ever
 * sent to the configured host.
 */
public final class ApiClient implements AutoCloseable {
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration HEARTBEAT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    /** status and body of an answer; retryAfterSec is 0 unless the API sent Retry-After. */
    public record Response(int status, String body, long retryAfterSec) {}

    private final URI base;
    private final String userAgent;
    private final HttpClient http;

    public ApiClient(URI base, String userAgent) {
        this.base = base;
        this.userAgent = userAgent;
        this.http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public URI base() {
        return base;
    }

    /** POST /v1/agent/register: no body, no token. */
    public Response register() throws IOException, InterruptedException {
        HttpRequest request = request("/v1/agent/register", REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return send(request);
    }

    public Response boot(String token, String json) throws IOException, InterruptedException {
        return postGzip("/v1/agent/boot", token, json, REQUEST_TIMEOUT);
    }

    /** Five-second limit end to end, so a slow API never holds the agent's thread for long. */
    public Response heartbeat(String token, String json) throws IOException, InterruptedException {
        return postGzip("/v1/agent/heartbeat", token, json, HEARTBEAT_TIMEOUT);
    }

    private Response postGzip(String path, String token, String json, Duration timeout) throws IOException, InterruptedException {
        HttpRequest request = request(path, timeout)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Content-Encoding", "gzip")
                .POST(HttpRequest.BodyPublishers.ofByteArray(gzip(json)))
                .build();
        return send(request);
    }

    private HttpRequest.Builder request(String path, Duration timeout) {
        return HttpRequest.newBuilder(URI.create(base + path))
                .timeout(timeout)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json");
    }

    private Response send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        String body;
        try (InputStream in = response.body()) {
            body = new String(in.readNBytes(MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
        }
        long retryAfter = response.headers().firstValue("Retry-After").map(ApiClient::parseRetryAfter).orElse(0L);
        return new Response(response.statusCode(), body, retryAfter);
    }

    static long parseRetryAfter(String value) {
        try {
            return Math.max(0, Long.parseLong(value.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static byte[] gzip(String json) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, json.length() / 2));
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(json.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
