// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.metrics.metric;

public class HistoricMetric {
    private final long[] periodsNanos;
    private final long[][] values;

    /** Harness only. */
    public HistoricMetric(long[] periodsNanos, long[][] values) {
        this.periodsNanos = periodsNanos;
        this.values = values;
    }

    public long[] getPeriodsNanos() { return periodsNanos.clone(); }

    public long[] getValues(int period) { return values[period].clone(); }
}
