// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * plugins/ModLintAgent/config.json. Without a valid apiToken the agent is
 * unlinked and does no network work at all.
 *
 * @param apiBaseUrl     null means the public API; set only to test against another instance
 * @param claimUrl       where the owner claims the server; useful until claimExpiresAt
 * @param claimExpiresAt Unix seconds
 * @param linkedAt       Unix seconds
 */
public record AgentConfig(
        String apiBaseUrl,
        String serverId,
        String apiToken,
        String claimUrl,
        Long claimExpiresAt,
        Long linkedAt) {

    public static final String DEFAULT_API = "https://api.modlint.com";
    /** Same shape the API checks in the Authorization header. */
    static final Pattern TOKEN = Pattern.compile("mlt_[A-Za-z0-9_-]{43}");
    static final Pattern SERVER_ID = Pattern.compile("[0-9a-fA-F-]{36}");
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost", "[::1]", "::1");
    private static final String NOTE = "Written by ModLint Agent. Run /modlint unlink to stop sending data and delete the token.";

    public static AgentConfig empty() {
        return new AgentConfig(null, null, null, null, null, null);
    }

    public boolean isLinked() {
        return serverId != null && SERVER_ID.matcher(serverId).matches()
                && apiToken != null && TOKEN.matcher(apiToken).matches();
    }

    /** Same API override, no link. */
    public AgentConfig unlinked() {
        return new AgentConfig(apiBaseUrl, null, null, null, null, null);
    }

    public AgentConfig linked(String serverId, String apiToken, String claimUrl, Long claimExpiresAt, long now) {
        return new AgentConfig(apiBaseUrl, serverId, apiToken, claimUrl, claimExpiresAt, now);
    }

    public URI apiBase() {
        return parseApiBase(apiBaseUrl);
    }

    /**
     * HTTPS only. Plain HTTP is accepted for a loopback address alone, so a local
     * test API works but the token never crosses a network in clear text.
     */
    static URI parseApiBase(String raw) {
        String s = raw == null || raw.isBlank() ? DEFAULT_API : raw.trim();
        URI u;
        try {
            u = new URI(s);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("apiBaseUrl is not a URL");
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty() || u.getRawUserInfo() != null || u.getRawQuery() != null || u.getRawFragment() != null) {
            throw new IllegalArgumentException("apiBaseUrl must be a plain https:// address");
        }
        boolean ok = "https".equals(scheme) || ("http".equals(scheme) && LOOPBACK.contains(host));
        if (!ok) throw new IllegalArgumentException("apiBaseUrl must use https (plain http only for 127.0.0.1 or localhost)");
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return URI.create(scheme + "://" + u.getRawAuthority() + path);
    }

    /** A missing file is an unlinked agent. A file that does not parse is an error: it is never overwritten silently. */
    public static AgentConfig load(Path file) throws IOException {
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            return empty();
        }
        Map<String, Object> obj;
        try {
            obj = Json.parseObject(text);
        } catch (IllegalArgumentException e) {
            throw new IOException("config.json is not valid JSON");
        }
        return new AgentConfig(
                Json.string(obj, "apiBaseUrl"),
                Json.string(obj, "serverId"),
                Json.string(obj, "apiToken"),
                Json.string(obj, "claimUrl"),
                Json.integer(obj, "claimExpiresAt"),
                Json.integer(obj, "linkedAt"));
    }

    /** Writes atomically. On POSIX systems the file is readable by its owner only, since it holds the token. */
    public void save(Path file) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Map<String, Object> obj = new LinkedHashMap<>();
        obj.put("_note", NOTE);
        if (apiBaseUrl != null) obj.put("apiBaseUrl", apiBaseUrl);
        if (serverId != null) obj.put("serverId", serverId);
        if (apiToken != null) obj.put("apiToken", apiToken);
        if (claimUrl != null) obj.put("claimUrl", claimUrl);
        if (claimExpiresAt != null) obj.put("claimExpiresAt", claimExpiresAt);
        if (linkedAt != null) obj.put("linkedAt", linkedAt);
        byte[] bytes = (Json.write(obj) + "\n").getBytes(StandardCharsets.UTF_8);

        Path tmp;
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            tmp = Files.createTempFile(dir, "config", ".tmp",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            tmp = Files.createTempFile(dir, "config", ".tmp");
        }
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Never prints the token. */
    @Override
    public String toString() {
        return "AgentConfig[linked=" + isLinked() + ", serverId=" + serverId + ", api=" + (apiBaseUrl == null ? DEFAULT_API : apiBaseUrl) + "]";
    }
}
