// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;

/** Median and 95th percentile tick time, in milliseconds, from tick lengths in nanoseconds. */
public record TickStats(double msptP50, double msptP95, int samples) {
    /** The API refuses anything above ten minutes per tick. */
    static final double MAX_MS = 600_000.0;

    /** Returns null when there is no usable sample: unknown stays unknown. */
    public static TickStats fromNanos(long[] nanos) {
        if (nanos == null) return null;
        long[] valid = Arrays.stream(nanos).filter(n -> n > 0).sorted().toArray();
        if (valid.length == 0) return null;
        return new TickStats(toMs(nearestRank(valid, 50)), toMs(nearestRank(valid, 95)), valid.length);
    }

    /** Nearest-rank percentile of a sorted array. */
    static long nearestRank(long[] sorted, int percentile) {
        int rank = (int) Math.ceil(percentile / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }

    static double toMs(long nanos) {
        double ms = BigDecimal.valueOf(nanos).divide(BigDecimal.valueOf(1_000_000L), 3, RoundingMode.HALF_UP).doubleValue();
        return Math.min(ms, MAX_MS);
    }
}
