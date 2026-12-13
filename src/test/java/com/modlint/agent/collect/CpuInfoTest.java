// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;

public class CpuInfoTest {
    static final String INTEL = """
            processor\t: 0
            vendor_id\t: GenuineIntel
            cpu family\t: 6
            model\t\t: 85
            model name\t: Intel(R) Xeon(R) Gold 6230R CPU @ 2.10GHz
            cpu MHz\t\t: 2100.000

            processor\t: 1
            vendor_id\t: GenuineIntel
            model name\t: Intel(R) Xeon(R) Gold 6230R CPU @ 2.10GHz
            """;

    public void testIntelTakesFirstModelName() {
        eq("Intel(R) Xeon(R) Gold 6230R CPU @ 2.10GHz", CpuInfo.parse(INTEL));
    }

    public void testAmdWithPaddingIsCollapsed() {
        String amd = "processor : 0\nmodel name      :   AMD EPYC 7763   64-Core Processor   \n";
        eq("AMD EPYC 7763 64-Core Processor", CpuInfo.parse(amd));
    }

    public void testWindowsLineEndings() {
        eq("AMD Ryzen 9 7950X 16-Core Processor", CpuInfo.parse("processor\t: 0\r\nmodel name\t: AMD Ryzen 9 7950X 16-Core Processor\r\n"));
    }

    public void testArmNeoverseFromPartNumber() {
        String ampere = """
                processor\t: 0
                BogoMIPS\t: 50.00
                Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x3
                CPU part\t: 0xd0c
                CPU revision\t: 1
                """;
        eq("Arm Neoverse-N1", CpuInfo.parse(ampere));
    }

    public void testUnknownArmPartStaysUnknown() {
        isNull(CpuInfo.parse("CPU implementer\t: 0x41\nCPU part\t: 0xfff\n"));
        isNull(CpuInfo.parse("CPU implementer\t: 0x61\nCPU part\t: 0x022\n"));
    }

    public void testEmptyOrBlankModelIsUnknown() {
        isNull(CpuInfo.parse(null));
        isNull(CpuInfo.parse(""));
        isNull(CpuInfo.parse("model name\t:   \n"));
    }

    public void testControlCharactersAreRemoved() {
        eq("Weird CPU", CpuInfo.parse("model name\t: Weird\u0007\u0000CPU\n"));
    }

    public void testOverlongModelIsUnknown() {
        isNull(CpuInfo.parse("model name\t: " + "x".repeat(CpuInfo.MAX_LENGTH + 1) + "\n"));
        eq("x".repeat(CpuInfo.MAX_LENGTH), CpuInfo.parse("model name\t: " + "x".repeat(CpuInfo.MAX_LENGTH) + "\n"));
    }
}
