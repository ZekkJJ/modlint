// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.assetstore;

import java.nio.file.Path;

public class AssetPack {
    private final String name;
    private final Path location;

    /** Harness only; the real constructor takes more. */
    public AssetPack(String name, Path location) {
        this.name = name;
        this.location = location;
    }

    public String getName() { return name; }

    public Path getPackLocation() { return location; }
}
