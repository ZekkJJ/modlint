// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

/** Console output. The agent logs a handful of lines per server start at most, never per heartbeat. */
public interface AgentLog {
    void info(String message);

    void warn(String message);
}
