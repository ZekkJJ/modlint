// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import java.util.Map;

public class PanelEnvTest {
    static final String UUID = "11111111-2222-3333-4444-555555555555";

    public void testPanelPresenceIsABooleanOnly() {
        PanelEnv p = PanelEnv.read(Map.of("P_SERVER_UUID", UUID, "P_SERVER_LOCATION", "us-east")::get);
        eq(true, p.isManagedPanel());
        eq("us-east", p.panelLocation());
        isTrue("the UUID value must not be kept anywhere", !p.toString().contains(UUID));
    }

    public void testNoPanel() {
        PanelEnv p = PanelEnv.read(Map.<String, String>of()::get);
        eq(false, p.isManagedPanel());
        isNull(p.panelLocation());
    }

    public void testLocationWithoutUuidIsStillReported() {
        PanelEnv p = PanelEnv.read(Map.of("P_SERVER_LOCATION", "Frankfurt")::get);
        eq(false, p.isManagedPanel());
        eq("Frankfurt", p.panelLocation());
    }

    public void testLocationIsCleaned() {
        eq("EU West", PanelEnv.read(Map.of("P_SERVER_LOCATION", "  EU\nWest \t")::get).panelLocation());
        isNull(PanelEnv.read(Map.of("P_SERVER_LOCATION", "   ")::get).panelLocation());
        isNull(PanelEnv.read(Map.of("P_SERVER_LOCATION", "x".repeat(65))::get).panelLocation());
    }
}
