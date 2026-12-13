// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.command.system;

import java.util.ArrayList;
import java.util.List;

public class CommandRegistry {
    /** Harness only. */
    public final List<AbstractCommand> registered = new ArrayList<>();

    public CommandRegistration registerCommand(AbstractCommand command) {
        registered.add(command);
        return new CommandRegistration();
    }
}
