// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.command.system;

import com.hypixel.hytale.server.core.Message;

public final class CommandContext {
    private final CommandSender sender;
    private final boolean player;

    public CommandContext(AbstractCommand command, CommandSender sender, String input) {
        this.sender = sender;
        this.player = false;
    }

    public void sendMessage(Message message) { sender.sendMessage(message); }
    public boolean isPlayer() { return player; }
    public CommandSender sender() { return sender; }
}
