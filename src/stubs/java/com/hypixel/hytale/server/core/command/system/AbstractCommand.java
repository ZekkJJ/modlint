// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.command.system;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public abstract class AbstractCommand {
    private final String name;
    private final String description;
    private final Map<String, AbstractCommand> subCommands = new LinkedHashMap<>();

    protected AbstractCommand(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getPermission() { return null; }
    public void addSubCommand(AbstractCommand command) { subCommands.put(command.getName(), command); }
    public Map<String, AbstractCommand> getSubCommands() { return subCommands; }

    protected abstract CompletableFuture<Void> execute(CommandContext context);

    /** Harness only: run this command the way the server would. */
    public CompletableFuture<Void> harnessRun(CommandContext context) { return execute(context); }
}
