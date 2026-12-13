// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.command.system.basecommands;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import java.util.concurrent.CompletableFuture;

public abstract class CommandBase extends AbstractCommand {
    public CommandBase(String name, String description) { super(name, description); }

    @Override
    protected final CompletableFuture<Void> execute(CommandContext context) {
        executeSync(context);
        return CompletableFuture.completedFuture(null);
    }

    protected abstract void executeSync(CommandContext context);
}
