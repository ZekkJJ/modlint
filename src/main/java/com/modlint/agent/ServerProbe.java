// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import com.modlint.agent.collect.LoadView;
import java.nio.file.Path;
import java.util.Collection;

/**
 * What the agent asks the game server. Every method returns null (or an empty
 * collection) when the server cannot answer, so unknown values stay unknown.
 */
public interface ServerProbe {
    /** The server build, as the server reports it. */
    String serverVersion();

    Integer playerCount();

    /** Recent tick lengths of every world, in nanoseconds, pooled. */
    long[] recentTickLengthsNanos();

    /** Files that may be mods: the mods folder plus the files of loaded plugins. */
    Collection<Path> modFileCandidates();

    /** Files never reported as mods: this agent's jar and the server jar. */
    Collection<Path> excludedFiles();

    /** How the mod files loaded: plugin states, asset packs, mods disabled in the server config. Null if unknown. */
    LoadView loadView();
}
