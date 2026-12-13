// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.plugin;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.CommandOwner;
import com.hypixel.hytale.server.core.command.system.CommandRegistry;

public abstract class PluginBase implements CommandOwner {
    private final HytaleLogger logger = HytaleLogger.get("plugin");
    private final CommandRegistry commands = new CommandRegistry();

    public PluginBase(PluginInit init) {}

    public String getName() { return getClass().getSimpleName(); }
    public HytaleLogger getLogger() { return logger; }
    public CommandRegistry getCommandRegistry() { return commands; }

    protected void setup() {}
    protected void start() {}
    protected void shutdown() {}
}
