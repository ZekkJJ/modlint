// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.common.plugin;

public class PluginIdentifier {
    private final String group;
    private final String name;

    public PluginIdentifier(String group, String name) {
        this.group = group;
        this.name = name;
    }

    public String getGroup() { return group; }

    public String getName() { return name; }

    @Override
    public String toString() { return group + ":" + name; }
}
