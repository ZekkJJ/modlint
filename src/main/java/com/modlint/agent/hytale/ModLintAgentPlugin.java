// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.modlint.agent.Agent;
import com.modlint.agent.collect.SystemSource;

/**
 * Plugin entry point, named by "Main" in manifest.json. Registers /modlint and
 * hands everything else to {@link Agent}. Nothing touches gameplay: no event
 * listener, no entity or world access, no packet.
 */
public final class ModLintAgentPlugin extends JavaPlugin {
    private Agent agent;

    // VERIFY: Hytale constructs plugins through this one-argument constructor.
    public ModLintAgentPlugin(JavaPluginInit init) {
        super(init);
    }

    // VERIFY: commands are registered in setup(), and start()/shutdown() bracket the server's run.
    @Override
    protected void setup() {
        agent = new Agent(
                Agent.defaultConfigFile(),
                new HytaleProbe(HytaleProbe.codeSource(ModLintAgentPlugin.class)),
                SystemSource.real(),
                new HytaleLog(this));
        getCommandRegistry().registerCommand(new ModLintCommand(agent));
    }

    @Override
    protected void start() {
        agent.start();
    }

    @Override
    protected void shutdown() {
        if (agent != null) agent.stop();
    }

    /** For the local harness. */
    public Agent agent() {
        return agent;
    }
}
