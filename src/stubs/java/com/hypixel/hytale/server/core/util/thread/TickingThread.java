// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.util.thread;

import com.hypixel.hytale.metrics.metric.HistoricMetric;

public abstract class TickingThread implements Runnable {
    private final HistoricMetric tickLengths;

    protected TickingThread(HistoricMetric tickLengths) { this.tickLengths = tickLengths; }

    @Override
    public void run() {}

    public HistoricMetric getBufferedTickLengthMetricSet() { return tickLengths; }
}
