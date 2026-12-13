// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.universe;

import java.util.LinkedHashMap;
import java.util.Map;

public class Universe {
    private static Universe instance;
    private final int players;
    private final Map<String, Object> worlds;

    private Universe(int players, Map<String, Object> worlds) {
        this.players = players;
        this.worlds = worlds;
    }

    /** Harness only. */
    public static void harnessInstall(int players, Map<String, Object> worlds) {
        instance = new Universe(players, new LinkedHashMap<>(worlds));
    }

    public static Universe get() { return instance; }

    public int getPlayerCount() { return players; }

    public Map<String, Object> getWorlds() { return worlds; }
}
