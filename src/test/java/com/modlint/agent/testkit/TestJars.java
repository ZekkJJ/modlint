// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.testkit;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes small mod archives for tests and the local run. */
public final class TestJars {
    private TestJars() {}

    /** A zip with an optional manifest.json and one filler entry so hashes differ by name. */
    public static Path write(Path file, String manifestJson) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (OutputStream os = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(os)) {
            if (manifestJson != null) {
                zip.putNextEntry(new ZipEntry("manifest.json"));
                zip.write(manifestJson.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("filler/" + file.getFileName() + ".txt"));
            zip.write(("content of " + file.getFileName()).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return file;
    }

    public static String manifest(String group, String name, String version) {
        return "{\"Group\":\"" + group + "\",\"Name\":\"" + name + "\",\"Version\":\"" + version
                + "\",\"Main\":\"com.example.Main\",\"ServerVersion\":\">=0.8.0\"}";
    }
}
