// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.util.function.Function;

/**
 * Pterodactyl-style panels (Wings) set P_SERVER_UUID and P_SERVER_LOCATION in
 * the server's environment. Only the presence of P_SERVER_UUID is kept: its
 * value identifies the server inside the host's panel and is never read past
 * the null check, stored or sent.
 */
public record PanelEnv(boolean isManagedPanel, String panelLocation) {
    public static final int MAX_LOCATION = 64;

    public static PanelEnv read(Function<String, String> env) {
        boolean managed = env.apply("P_SERVER_UUID") != null;
        String location = Text.clean(env.apply("P_SERVER_LOCATION"), MAX_LOCATION);
        return new PanelEnv(managed, location);
    }
}
