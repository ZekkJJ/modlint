// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the server says about how its mod files loaded, in plain Java types.
 * Each part is null when the server could not answer, and then the agent
 * reports "can't tell" (null) rather than guessing.
 *
 * @param pluginStates  for each plugin jar (normalized path), the plugin's state name:
 *                      ENABLED, FAILED, DISABLED, or a step on the way (NONE, SETUP, START, SHUTDOWN)
 * @param packLocations normalized paths of the registered asset packs
 * @param disabledIds   "Group:Name" ids the server config sets to enabled=false
 */
public record LoadView(Map<Path, String> pluginStates, Set<Path> packLocations, Set<String> disabledIds) {
    public static final String ENABLED = "enabled";
    public static final String FAILED = "failed";
    public static final String DISABLED = "disabled";
    public static final String NOT_LOADED = "not-loaded";
    public static final String PACK = "pack";
    /** Every value the agent may send, in the order /modlint status lists them. */
    public static final List<String> VALUES = List.of(ENABLED, FAILED, DISABLED, NOT_LOADED, PACK);

    /**
     * The load status of one mod file, or null when it can't be told.
     *
     * @param hasMain whether the file's manifest names a Main class, i.e. it is meant to load as a plugin
     * @param id      the manifest's "Group:Name", used only to look up the server config
     */
    public String classify(Path file, boolean hasMain, String id) {
        Path f = normalize(file);
        String state = pluginStates == null ? null : pluginStates.get(f);
        if (state != null) {
            return switch (state) {
                case "ENABLED" -> ENABLED;
                case "FAILED" -> FAILED;
                case "DISABLED" -> DISABLED;
                default -> null; // still setting up or starting, or shutting down: no verdict
            };
        }
        if (hasMain) {
            if (pluginStates == null) return null;
            if (id != null && disabledIds != null && disabledIds.contains(id)) return DISABLED;
            return NOT_LOADED;
        }
        return packLocations != null && packLocations.contains(f) ? PACK : null;
    }

    /** When one jar holds several plugins, the most telling state wins: FAILED, then DISABLED, then the rest. */
    public static String worse(String a, String b) {
        return rank(b) > rank(a) ? b : a;
    }

    private static int rank(String state) {
        return switch (state) {
            case "FAILED" -> 3;
            case "DISABLED" -> 2;
            case "ENABLED" -> 1;
            default -> 0;
        };
    }

    /** The same file reached by different paths (relative, through a link) compares equal. */
    public static Path normalize(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException | RuntimeException e) {
            return p.toAbsolutePath().normalize();
        }
    }
}
