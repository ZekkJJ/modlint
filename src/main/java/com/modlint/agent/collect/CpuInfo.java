// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.util.Locale;
import java.util.Map;

/** Reads the CPU model name from the text of Linux /proc/cpuinfo. */
public final class CpuInfo {
    public static final int MAX_LENGTH = 128;

    // VERIFY: part numbers copied from the Linux kernel's arch/arm64/include/asm/cputype.h
    // (implementer 0x41 = Arm Ltd). arm64 kernels print no "model name" line, so without
    // this table an Ampere Altra or Graviton box would report no CPU at all.
    private static final Map<String, String> ARM_PARTS = Map.of(
            "0xd0c", "Arm Neoverse-N1",
            "0xd40", "Arm Neoverse-V1",
            "0xd49", "Arm Neoverse-N2",
            "0xd4f", "Arm Neoverse-V2");

    private CpuInfo() {}

    /** Returns the first non-empty "model name", or a known Arm core, or null. */
    public static String parse(String cpuinfo) {
        if (cpuinfo == null) return null;
        String implementer = null;
        String part = null;
        for (String line : cpuinfo.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            switch (key) {
                case "model name" -> {
                    String model = Text.clean(value, MAX_LENGTH);
                    if (model != null) return model;
                }
                case "cpu implementer" -> {
                    if (implementer == null) implementer = value.toLowerCase(Locale.ROOT);
                }
                case "cpu part" -> {
                    if (part == null) part = value.toLowerCase(Locale.ROOT);
                }
                default -> { }
            }
        }
        if ("0x41".equals(implementer) && part != null) return ARM_PARTS.get(part);
        return null;
    }
}
