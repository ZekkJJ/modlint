// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.modlint.agent.Agent;
import com.modlint.agent.Agent.LinkResult;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** /modlint link | unlink | status. Console and operators only. */
final class ModLintCommand extends AbstractCommandCollection {
    // VERIFY: AbstractCommandCollection routes "/modlint <sub>" to the sub-command named <sub>.
    ModLintCommand(Agent agent) {
        super("modlint", "Connect this server to ModLint, or see what it sends");
        addSubCommand(new Link(agent));
        addSubCommand(new Unlink(agent));
        addSubCommand(new Status(agent));
    }

    /**
     * The console may always run these. A player needs the command's permission
     * node; a command without a node is refused to players outright, so the
     * default can never be "everyone".
     */
    // VERIFY: the framework gives plugin commands a generated permission node that
    // operators hold (for example through a "*" grant) and other players do not.
    static boolean allowed(AbstractCommand command, CommandContext ctx) {
        try {
            if (!ctx.isPlayer()) return true;
            String node = command.getPermission();
            return node != null && ctx.sender().hasPermission(node);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
    }

    static final class Link extends AbstractAsyncCommand {
        private final Agent agent;

        Link(Agent agent) {
            super("link", "Link this server to ModLint and start sending hardware and performance data");
            this.agent = agent;
        }

        // VERIFY: the framework accepts a future that completes later, off the command thread,
        // and sendMessage may be called from the agent's thread.
        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            if (!allowed(this, ctx)) {
                say(ctx, "Only the console or an operator can run /modlint link.");
                return CompletableFuture.completedFuture(null);
            }
            say(ctx, "Linking this server to ModLint...");
            return agent.link().handle((result, error) -> {
                try {
                    reply(ctx, error == null ? result : LinkResult.failed("unexpected error"));
                } catch (RuntimeException | LinkageError e) {
                    // The sender may have left; the console log already has the claim link.
                }
                return null;
            });
        }

        private static void reply(CommandContext ctx, LinkResult r) {
            switch (r.status()) {
                case LINKED -> {
                    long minutes = r.claimExpiresAt() == null ? 15
                            : Math.max(1, (r.claimExpiresAt() - System.currentTimeMillis() / 1000 + 30) / 60);
                    say(ctx, "Linked. Open this link within " + minutes + " minutes to claim the server:");
                    if (r.claimUrl() != null) {
                        // VERIFY: Message.link(url) makes the text clickable in chat.
                        ctx.sendMessage(Message.raw(r.claimUrl()).link(r.claimUrl()));
                    }
                    say(ctx, "/modlint status shows what is sent. /modlint unlink stops it and deletes the token.");
                }
                case ALREADY_LINKED -> say(ctx, "This server is already linked. /modlint status shows the details; /modlint unlink stops it.");
                case IN_PROGRESS -> say(ctx, "A link request is already running.");
                case RATE_LIMITED -> say(ctx, "ModLint is limiting link requests from this address. Try again in "
                        + Math.max(1, (r.retryAfterSec() + 59) / 60) + " minutes.");
                case FAILED -> say(ctx, "Could not link: " + r.detail() + ". Nothing was saved.");
            }
        }
    }

    static final class Unlink extends CommandBase {
        private final Agent agent;

        Unlink(Agent agent) {
            super("unlink", "Stop sending data to ModLint and delete the saved token");
            this.agent = agent;
        }

        @Override
        protected void executeSync(CommandContext ctx) {
            if (!allowed(this, ctx)) {
                say(ctx, "Only the console or an operator can run /modlint unlink.");
                return;
            }
            try {
                boolean was = agent.unlink();
                say(ctx, was
                        ? "Unlinked. Nothing more is sent, and the token was deleted from config.json."
                        : "This server was not linked. Nothing is sent.");
                if (was) {
                    say(ctx, "What ModLint already received follows its retention: raw heartbeats 48 hours, hourly summaries 30 days.");
                    say(ctx, "If the server was claimed, its owner can delete all of it now with Unlink server on the ModLint dashboard.");
                }
            } catch (IOException e) {
                say(ctx, "Stopped sending, but could not rewrite config.json (" + e.getMessage() + "). Delete the apiToken line by hand.");
            }
        }
    }

    static final class Status extends CommandBase {
        private final Agent agent;

        Status(Agent agent) {
            super("status", "Show whether this server is linked and what it last sent");
            this.agent = agent;
        }

        @Override
        protected void executeSync(CommandContext ctx) {
            if (!allowed(this, ctx)) {
                say(ctx, "Only the console or an operator can run /modlint status.");
                return;
            }
            for (String line : agent.statusLines()) say(ctx, line);
        }
    }
}
