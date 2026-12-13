// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.plugin;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class PluginManager {
    public static final Path MODS_PATH = Path.of("mods");
    private static final PluginManager INSTANCE = new PluginManager();
    /** Harness only: plugins the fake server reports as loaded. */
    public static final List<PluginBase> HARNESS_PLUGINS = new ArrayList<>();

    public static PluginManager get() { return INSTANCE; }

    public List<PluginBase> getPlugins() { return new ArrayList<>(HARNESS_PLUGINS); }
}
