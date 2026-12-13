// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core;

public class Message {
    private final String text;
    private String link;

    protected Message(String text) { this.text = text; }

    public static Message raw(String text) { return new Message(text); }

    public Message link(String url) {
        this.link = url;
        return this;
    }

    public String getRawText() { return text; }

    @Override
    public String toString() { return link == null ? text : text + " <" + link + ">"; }
}
