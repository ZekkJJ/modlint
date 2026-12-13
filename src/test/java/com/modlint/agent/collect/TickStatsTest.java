// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;

public class TickStatsTest {
    public void testPercentilesInMilliseconds() {
        long[] nanos = new long[100];
        for (int i = 0; i < 100; i++) nanos[i] = (i + 1) * 1_000_000L; // 1..100 ms, shuffled below
        for (int i = 0; i < 100; i += 2) {
            long t = nanos[i];
            nanos[i] = nanos[99 - i];
            nanos[99 - i] = t;
        }
        TickStats s = TickStats.fromNanos(nanos);
        eq(50.0, s.msptP50());
        eq(95.0, s.msptP95());
        eq(100, s.samples());
    }

    public void testRoundsToMicroseconds() {
        TickStats s = TickStats.fromNanos(new long[] {12_345_678L});
        eq(12.346, s.msptP50());
        eq(12.346, s.msptP95());
    }

    public void testZeroAndNegativeSamplesAreIgnored() {
        TickStats s = TickStats.fromNanos(new long[] {0, -4, 2_000_000L});
        eq(2.0, s.msptP50());
        eq(1, s.samples());
    }

    public void testNoSamplesIsUnknown() {
        isNull(TickStats.fromNanos(null));
        isNull(TickStats.fromNanos(new long[0]));
        isNull(TickStats.fromNanos(new long[] {0, 0}));
    }

    public void testCappedAtApiMaximum() {
        eq(600_000.0, TickStats.fromNanos(new long[] {Long.MAX_VALUE}).msptP95());
    }
}
