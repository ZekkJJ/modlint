// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core;

import com.hypixel.hytale.server.core.config.ModConfig;
import java.util.LinkedHashMap;
import java.util.Map;

public class HytaleServerConfig {
    private final Map<Object, ModConfig> mods;

    /** Harness only. */
    public HytaleServerConfig(Map<Object, ModConfig> mods) {
        this.mods = mods == null ? null : new LinkedHashMap<>(mods);
    }

    public Map<Object, ModConfig> getModConfig() { return mods; }
}
