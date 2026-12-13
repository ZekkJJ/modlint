// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.hytale;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.modlint.agent.AgentLog;
import java.util.logging.Level;

/** Writes through the plugin's own logger, so lines carry the plugin's name in the console. */
final class HytaleLog implements AgentLog {
    private final PluginBase plugin;

    HytaleLog(PluginBase plugin) {
        this.plugin = plugin;
    }

    @Override
    public void info(String message) {
        log(Level.INFO, message);
    }

    @Override
    public void warn(String message) {
        log(Level.WARNING, message);
    }

    private void log(Level level, String message) {
        try {
            // VERIFY: HytaleLogger.at(Level) returns HytaleLogger.Api, which extends Flogger's
            // LoggingApi; log(String) is Flogger's and prints the text as is (no formatting).
            plugin.getLogger().at(level).log(message);
        } catch (RuntimeException | LinkageError e) {
            System.out.println("[ModLintAgent] " + message);
        }
    }
}
