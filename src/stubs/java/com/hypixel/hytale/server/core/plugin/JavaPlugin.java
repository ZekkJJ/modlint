// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.plugin;

import java.nio.file.Path;

public abstract class JavaPlugin extends PluginBase {
    private Path file;

    public JavaPlugin(JavaPluginInit init) { super(init); }

    public Path getFile() { return file; }

    /** Harness only. */
    public void harnessSetFile(Path file) { this.file = file; }
}
