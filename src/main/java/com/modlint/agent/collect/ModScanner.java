// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import com.modlint.agent.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Hashes mod archives and reads their manifest.json. It only opens the files
 * as zip archives: no class is loaded and no game hook is touched.
 */
public final class ModScanner {
    /** The API accepts at most 2000 mods per boot report. */
    public static final int MAX_MODS = 2000;
    public static final int MAX_ID = 128;
    public static final int MAX_VERSION = 64;
    static final int MAX_MANIFEST_BYTES = 64 * 1024;

    /**
     * One mod as reported. fileName and hasMain stay local: they are used on the
     * server, never sent. load is one of {@link LoadView#VALUES} or null.
     */
    public record ModFile(String fileName, String sha256, String id, String version, boolean hasMain, String load) {
        ModFile withLoad(String value) {
            return new ModFile(fileName, sha256, id, version, hasMain, value);
        }
    }

    record Manifest(String id, String version, boolean hasMain) {
        static final Manifest NONE = new Manifest(null, null, false);
    }

    private ModScanner() {}

    /** The .jar and .zip files directly inside {@code dir}; empty when it cannot be listed. */
    public static List<Path> listArchives(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(ModScanner::isArchiveName).collect(Collectors.toList());
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /**
     * Keeps regular .jar and .zip files, drops duplicates and anything in
     * {@code exclude} (this agent's own jar, the server jar), and sorts by name
     * so the report does not depend on load order.
     */
    public static List<Path> select(Collection<Path> candidates, Collection<Path> exclude) {
        Set<Path> skip = exclude.stream().filter(p -> p != null).map(ModScanner::normalize).collect(Collectors.toSet());
        Map<Path, Path> unique = new LinkedHashMap<>();
        for (Path p : candidates) {
            if (p == null || !isArchiveName(p)) continue;
            Path n = normalize(p);
            if (skip.contains(n) || !Files.isRegularFile(n)) continue;
            unique.putIfAbsent(n, n);
        }
        return unique.keySet().stream()
                .sorted(Comparator.comparing((Path p) -> p.getFileName().toString().toLowerCase(Locale.ROOT))
                        .thenComparing(Path::toString))
                .limit(MAX_MODS)
                .collect(Collectors.toList());
    }

    /** Hashes and reads every file; a file that cannot be read is left out. */
    public static List<ModFile> describeAll(List<Path> files) {
        return describeAll(files, null);
    }

    /** The same, with each file's load status from {@code view} (null: unknown for all). */
    public static List<ModFile> describeAll(List<Path> files, LoadView view) {
        List<ModFile> out = new ArrayList<>(files.size());
        for (Path f : files) {
            try {
                ModFile m = describe(f);
                out.add(view == null ? m : m.withLoad(view.classify(f, m.hasMain(), m.id())));
            } catch (IOException | RuntimeException e) {
                // Unreadable (locked, deleted mid-scan): skip it rather than guess.
            }
        }
        return out;
    }

    public static ModFile describe(Path file) throws IOException {
        Manifest m = readManifest(file);
        return new ModFile(file.getFileName().toString(), sha256(file), m.id(), m.version(), m.hasMain(), null);
    }

    public static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static Manifest readManifest(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry("manifest.json");
            if (entry == null || entry.isDirectory()) return Manifest.NONE;
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] bytes = in.readNBytes(MAX_MANIFEST_BYTES + 1);
                if (bytes.length > MAX_MANIFEST_BYTES) return Manifest.NONE;
                return parseManifest(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            return Manifest.NONE;
        }
    }

    /**
     * Mod id is "Group:Name", the form Hytale manifests use for dependencies;
     * just "Name" when there is no group. Fields that are missing, not text or
     * too long stay null. hasMain says whether "Main" names a class, that is,
     * whether the server should load the file as a plugin; the class name itself
     * is not kept.
     */
    // VERIFY: manifest keys are PascalCase (Group, Name, Version), as in published mods
    // and in ModLint's manifest parser; Hytale's own codec was not read.
    static Manifest parseManifest(String json) {
        Map<String, Object> obj;
        try {
            obj = Json.parseObject(json);
        } catch (IllegalArgumentException e) {
            return Manifest.NONE;
        }
        String group = Text.clean(Json.string(obj, "Group"), MAX_ID);
        String name = Text.clean(Json.string(obj, "Name"), MAX_ID);
        String id = name == null ? null : Text.clean(group == null ? name : group + ":" + name, MAX_ID);
        String version = Text.clean(Json.string(obj, "Version"), MAX_VERSION);
        String main = Json.string(obj, "Main");
        return new Manifest(id, version, main != null && !main.isBlank());
    }

    static boolean isArchiveName(Path p) {
        Path name = p.getFileName();
        if (name == null) return false;
        String n = name.toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".jar") || n.endsWith(".zip");
    }

    private static Path normalize(Path p) {
        return p.toAbsolutePath().normalize();
    }
}
