// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.fails;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.modlint.agent.testkit.FakeApi;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

public class AgentConfigTest {
    public void testMissingFileIsUnlinked() throws Exception {
        AgentConfig c = AgentConfig.load(Files.createTempDirectory("cfg").resolve("config.json"));
        eq(false, c.isLinked());
        eq("https://api.modlint.com", c.apiBase().toString());
    }

    public void testSaveAndLoad() throws Exception {
        Path file = Files.createTempDirectory("cfg").resolve("plugins/ModLintAgent/config.json");
        AgentConfig c = AgentConfig.empty().linked(FakeApi.SERVER_ID, FakeApi.TOKEN, "https://www.modlint.com/claim/TEST00", 1765650000L, 1765649100L);
        c.save(file);
        AgentConfig back = AgentConfig.load(file);
        eq(c, back);
        eq(true, back.isLinked());
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            eq("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
        try (var s = Files.list(file.getParent())) {
            eq("no temp files left", 1L, s.count());
        }
    }

    public void testToStringHidesToken() {
        AgentConfig c = AgentConfig.empty().linked(FakeApi.SERVER_ID, FakeApi.TOKEN, null, null, 0);
        isTrue("token in toString", !c.toString().contains(FakeApi.TOKEN));
    }

    public void testUnlinkedKeepsOnlyApiOverride() {
        AgentConfig c = new AgentConfig("http://127.0.0.1:8787", FakeApi.SERVER_ID, FakeApi.TOKEN, "u", 1L, 2L).unlinked();
        eq(new AgentConfig("http://127.0.0.1:8787", null, null, null, null, null), c);
    }

    public void testMalformedTokenIsNotLinked() {
        eq(false, AgentConfig.empty().linked(FakeApi.SERVER_ID, "mlt_short", null, null, 0).isLinked());
        eq(false, AgentConfig.empty().linked("not-a-uuid", FakeApi.TOKEN, null, null, 0).isLinked());
    }

    public void testBrokenJsonIsAnError() throws Exception {
        Path file = Files.createTempDirectory("cfg").resolve("config.json");
        Files.writeString(file, "{oops");
        fails(IOException.class, () -> AgentConfig.load(file));
    }

    public void testApiBaseRules() {
        eq("https://api.modlint.com", AgentConfig.parseApiBase(null).toString());
        eq("https://api.example.test/base", AgentConfig.parseApiBase("https://api.example.test/base/").toString());
        eq("http://127.0.0.1:8787", AgentConfig.parseApiBase("http://127.0.0.1:8787").toString());
        eq("http://localhost:8787", AgentConfig.parseApiBase("http://LOCALHOST:8787/").toString().toLowerCase());
        eq("http://[::1]:8787", AgentConfig.parseApiBase("http://[::1]:8787").toString());
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("http://api.modlint.com"));
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("http://192.168.1.10:8787"));
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("ftp://x"));
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("https://user:pw@api.modlint.com"));
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("https://api.modlint.com/?x=1"));
        fails(IllegalArgumentException.class, () -> AgentConfig.parseApiBase("not a url"));
    }
}
