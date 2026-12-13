// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.logger;

import java.util.logging.Level;

public class HytaleLogger {
    private final String name;

    private HytaleLogger(String name) { this.name = name; }

    public static HytaleLogger get(String name) { return new HytaleLogger(name); }

    public Api at(Level level) {
        return message -> System.out.println("[" + level.getName() + "] [" + name + "] " + message);
    }

    /** In the real server this extends Flogger's LoggingApi, which declares log(String). */
    public interface Api {
        void log(String message);
    }
}
