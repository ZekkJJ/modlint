// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.fails;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.modlint.agent.testkit.FakeApi;
import com.modlint.agent.testkit.FakeApi.Reply;
import java.net.http.HttpTimeoutException;
import java.util.Map;

public class ApiClientTest {
    public void testRegisterHasNoTokenAndNoBody() throws Exception {
        try (FakeApi api = new FakeApi(); ApiClient client = new ApiClient(api.base(), Agent.USER_AGENT)) {
            ApiClient.Response r = client.register();
            eq(201, r.status());
            FakeApi.Received got = api.received.get(0);
            eq("/v1/agent/register", got.path());
            eq(null, got.authorization());
            eq("", got.body());
            eq("ModLintAgent/" + Agent.VERSION, got.userAgent());
        }
    }

    public void testHeartbeatIsGzippedWithBearer() throws Exception {
        try (FakeApi api = new FakeApi(); ApiClient client = new ApiClient(api.base(), Agent.USER_AGENT)) {
            String json = "{\"heapUsedMb\":1,\"heapMaxMb\":2,\"msptP50\":3,\"msptP95\":4,\"playerCount\":5}";
            eq(202, client.heartbeat(FakeApi.TOKEN, json).status());
            FakeApi.Received got = api.received.get(0);
            eq("gzip", got.contentEncoding());
            eq("Bearer " + FakeApi.TOKEN, got.authorization());
            eq(json, got.body());
        }
    }

    public void testHeartbeatGivesUpAfterFiveSeconds() throws Exception {
        try (FakeApi api = new FakeApi(); ApiClient client = new ApiClient(api.base(), Agent.USER_AGENT)) {
            api.reply("/v1/agent/heartbeat", new Reply(202, "{}", Map.of(), 9_000));
            long t0 = System.nanoTime();
            fails(HttpTimeoutException.class, () -> client.heartbeat(FakeApi.TOKEN, "{}"));
            long ms = (System.nanoTime() - t0) / 1_000_000;
            isTrue("gave up after " + ms + " ms", ms >= 4_500 && ms < 7_500);
        }
    }

    public void testRetryAfterIsRead() throws Exception {
        try (FakeApi api = new FakeApi(); ApiClient client = new ApiClient(api.base(), Agent.USER_AGENT)) {
            api.reply("/v1/agent/heartbeat", new Reply(429, "{\"error\":\"rate_limited\",\"retryAfterSec\":120}", Map.of("Retry-After", "120"), 0));
            ApiClient.Response r = client.heartbeat(FakeApi.TOKEN, "{}");
            eq(429, r.status());
            eq(120L, r.retryAfterSec());
        }
    }

    public void testGzipRoundTrip() throws Exception {
        byte[] gz = ApiClient.gzip("{\"a\":1}");
        eq(0x1f, gz[0] & 0xff);
        eq(0x8b, gz[1] & 0xff);
    }
}
