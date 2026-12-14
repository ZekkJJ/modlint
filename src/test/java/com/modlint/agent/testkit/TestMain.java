// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.testkit;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Runs every public no-argument method whose name starts with "test" in the
 * classes below. Argument: the folder where payload fixtures are written for
 * tools/check-schemas.ts.
 */
public final class TestMain {
    private static final String[] TESTS = {
        "com.modlint.agent.JsonTest",
        "com.modlint.agent.collect.TextTest",
        "com.modlint.agent.collect.CpuInfoTest",
        "com.modlint.agent.collect.CgroupMemoryTest",
        "com.modlint.agent.collect.PanelEnvTest",
        "com.modlint.agent.collect.TickStatsTest",
        "com.modlint.agent.collect.ModScannerTest",
        "com.modlint.agent.collect.LoadViewTest",
        "com.modlint.agent.ReportsTest",
        "com.modlint.agent.UpdateNoticeTest",
        "com.modlint.agent.AgentConfigTest",
        "com.modlint.agent.ApiClientTest",
        "com.modlint.agent.AgentTest",
        "com.modlint.agent.hytale.HytaleProbeTest",
    };

    public static void main(String[] args) throws Exception {
        if (args.length > 0) System.setProperty("modlint.test.fixtures", args[0]);
        int passed = 0;
        int failed = 0;
        for (String name : TESTS) {
            Class<?> type = Class.forName(name);
            Method[] methods = type.getMethods();
            Arrays.sort(methods, Comparator.comparing(Method::getName));
            for (Method m : methods) {
                if (!m.getName().startsWith("test") || m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())) continue;
                String label = type.getSimpleName() + "." + m.getName();
                long t0 = System.nanoTime();
                try {
                    m.invoke(type.getDeclaredConstructor().newInstance());
                    passed++;
                    System.out.printf("  ok    %s (%d ms)%n", label, (System.nanoTime() - t0) / 1_000_000);
                } catch (InvocationTargetException e) {
                    failed++;
                    System.out.println("  FAIL  " + label + ": " + e.getCause());
                    e.getCause().printStackTrace(System.out);
                }
            }
        }
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
