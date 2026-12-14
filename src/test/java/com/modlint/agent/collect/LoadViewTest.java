// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LoadViewTest {
    public void testPluginStateDecides() throws Exception {
        Path a = Files.writeString(Files.createTempDirectory("load").resolve("a.jar"), "a");
        Map<Path, String> states = new HashMap<>();
        LoadView v = new LoadView(states, Set.of(LoadView.normalize(a)), Set.of("G:A"));
        String[][] cases = {{"ENABLED", "enabled"}, {"FAILED", "failed"}, {"DISABLED", "disabled"}};
        for (String[] c : cases) {
            states.put(LoadView.normalize(a), c[0]);
            eq(c[1], v.classify(a, true, "G:A"));
            eq(c[1], v.classify(a, false, null)); // a loaded plugin's state wins over the pack and config checks
        }
        for (String transitional : new String[] {"NONE", "SETUP", "START", "SHUTDOWN", "UNKNOWN"}) {
            states.put(LoadView.normalize(a), transitional);
            isNull(v.classify(a, true, "G:A"));
        }
    }

    public void testPluginJarWithoutAPlugin() throws Exception {
        Path x = Files.writeString(Files.createTempDirectory("load").resolve("x.jar"), "x");
        LoadView v = new LoadView(Map.of(), null, Set.of("G:Off"));
        eq("not-loaded", v.classify(x, true, "G:Broken"));
        eq("disabled", v.classify(x, true, "G:Off"));
        eq("not-loaded", v.classify(x, true, null));
        eq("not-loaded", new LoadView(Map.of(), null, null).classify(x, true, "G:Off")); // config unreadable
        isNull(new LoadView(null, null, Set.of("G:Off")).classify(x, true, "G:Off")); // plugin list unreadable
    }

    public void testAssetPacks() throws Exception {
        Path dir = Files.createTempDirectory("load");
        Path pack = Files.writeString(dir.resolve("pack.zip"), "p");
        Path other = Files.writeString(dir.resolve("other.zip"), "o");
        LoadView v = new LoadView(Map.of(), Set.of(LoadView.normalize(pack)), null);
        eq("pack", v.classify(pack, false, "Art:Pack"));
        isNull(v.classify(other, false, "Art:Other"));
        isNull(new LoadView(Map.of(), null, null).classify(pack, false, null));
        // Meant to be a plugin (has Main) but none loaded: that is the news, pack or not.
        eq("not-loaded", v.classify(pack, true, "Art:Pack"));
    }

    public void testSameFileByAnotherPath() throws Exception {
        Path dir = Files.createTempDirectory("load");
        Files.createDirectories(dir.resolve("sub"));
        Path a = Files.writeString(dir.resolve("a.jar"), "a");
        LoadView v = new LoadView(Map.of(LoadView.normalize(dir.resolve("sub/../a.jar")), "ENABLED"), null, null);
        eq("enabled", v.classify(a, true, null));
        eq(LoadView.normalize(a), LoadView.normalize(dir.resolve("sub").resolve("..").resolve("a.jar")));
    }

    public void testWorseStateWins() {
        eq("FAILED", LoadView.worse("ENABLED", "FAILED"));
        eq("FAILED", LoadView.worse("FAILED", "ENABLED"));
        eq("DISABLED", LoadView.worse("ENABLED", "DISABLED"));
        eq("ENABLED", LoadView.worse("START", "ENABLED"));
        eq("START", LoadView.worse("START", "SETUP"));
    }

    public void testValues() {
        eq(List.of("enabled", "failed", "disabled", "not-loaded", "pack"), LoadView.VALUES);
    }
}
