// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Where hardware facts come from. The real source reads Linux pseudo-files,
 * the environment and the JVM; tests pass fakes.
 *
 * @param readFile returns a small text file, or null when it is missing or unreadable
 * @param env      returns an environment variable, or null
 * @param linux    whether /proc and /sys may be read at all
 */
public record SystemSource(
        Function<String, String> readFile,
        Function<String, String> env,
        boolean linux,
        int javaFeatureVersion,
        LongSupplier maxHeapBytes,
        LongSupplier usedHeapBytes) {

    private static final int MAX_FILE_BYTES = 1024 * 1024;

    public static SystemSource real() {
        Runtime rt = Runtime.getRuntime();
        return new SystemSource(
                SystemSource::readSmallFile,
                System::getenv,
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux"),
                Runtime.version().feature(),
                rt::maxMemory,
                () -> rt.totalMemory() - rt.freeMemory());
    }

    /** /proc files report a size of 0, so this reads until EOF with a cap instead of trusting the size. */
    static String readSmallFile(String path) {
        try (InputStream in = Files.newInputStream(Path.of(path))) {
            byte[] bytes = in.readNBytes(MAX_FILE_BYTES);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | InvalidPathException | SecurityException e) {
            return null;
        }
    }
}
