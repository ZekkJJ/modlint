// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Builds modlint-agent with nothing but JDK 25:
 *
 *   java tools/Build.java            compile, test, package, check the jar
 *   java tools/Build.java localrun   the same, then drive the plugin against a local API
 *                                    (default http://127.0.0.1:8787; pass another URL after it)
 *   java tools/Build.java version    print the version from manifest.json and stop
 *
 * Hytale classes come from src/stubs, signature copies used at compile time only.
 */
public class Build {
    static final int JAVA_RELEASE = 25;
    static final int CLASS_MAJOR = 69; // Java 25
    static final long MAX_JAR_BYTES = 100 * 1024;
    /** Fixed entry time so the same sources give the same jar bytes. */
    static final FileTime ENTRY_TIME = FileTime.fromMillis(1767225600000L); // 2026-01-01T00:00:00Z

    static final Path ROOT = Path.of("").toAbsolutePath();
    /** The one version source is manifest.json; Agent.VERSION must say the same. */
    static final String VERSION = readVersion();
    static final Path BUILD = ROOT.resolve("build");
    static final Path STUB_CLASSES = BUILD.resolve("stubs");
    static final Path CLASSES = BUILD.resolve("classes");
    static final Path TEST_CLASSES = BUILD.resolve("test-classes");
    static final Path FIXTURES = BUILD.resolve("schema-fixtures");
    static final Path JAR = BUILD.resolve("libs").resolve("modlint-agent-" + VERSION + ".jar");

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("version")) {
            System.out.println(VERSION);
            return;
        }
        if (Runtime.version().feature() < JAVA_RELEASE) fail("JDK " + JAVA_RELEASE + " or newer is required.");

        deleteTree(BUILD);
        compile("stubs", ROOT.resolve("src/stubs/java"), STUB_CLASSES, List.of());
        compile("main", ROOT.resolve("src/main/java"), CLASSES, List.of(STUB_CLASSES));
        copyTree(ROOT.resolve("src/main/resources"), CLASSES);
        compile("tests", ROOT.resolve("src/test/java"), TEST_CLASSES, List.of(CLASSES, STUB_CLASSES));

        int code = java(ROOT, List.of(TEST_CLASSES, CLASSES, STUB_CLASSES), "com.modlint.agent.testkit.TestMain",
                List.of(FIXTURES.toString()), List.of());
        if (code != 0) fail("Tests failed.");

        packageJar();
        checkJar();

        if (args.length > 0 && args[0].equals("localrun")) {
            localRun(args.length > 1 ? args[1] : "http://127.0.0.1:8787");
        }
    }

    static String readVersion() {
        try {
            if (!Files.isDirectory(ROOT.resolve("src/main/java"))) fail("Run from the modlint-agent folder.");
            String manifest = Files.readString(ROOT.resolve("src/main/resources/manifest.json"));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"Version\"\\s*:\\s*\"([^\"]*)\"").matcher(manifest);
            if (!m.find()) fail("manifest.json has no Version.");
            String v = m.group(1);
            if (!v.matches("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")) fail("Version " + v + " is not MAJOR.MINOR.PATCH.");
            String agent = Files.readString(ROOT.resolve("src/main/java/com/modlint/agent/Agent.java"));
            if (!agent.contains("public static final String VERSION = \"" + v + "\";")) {
                fail("Agent.VERSION does not match manifest.json Version " + v + ".");
            }
            return v;
        } catch (IOException e) {
            fail("Cannot read the version: " + e.getMessage());
            return null;
        }
    }

    // ----- steps -----

    static void compile(String label, Path sources, Path out, List<Path> classpath) throws IOException {
        List<String> files;
        try (Stream<Path> s = Files.walk(sources)) {
            files = s.filter(p -> p.toString().endsWith(".java")).map(Path::toString).sorted().toList();
        }
        Files.createDirectories(out);
        List<String> options = new ArrayList<>(List.of(
                "--release", String.valueOf(JAVA_RELEASE),
                "-encoding", "UTF-8",
                "-Xlint:all,-serial,-processing",
                "-Werror",
                "-d", out.toString()));
        if (!classpath.isEmpty()) {
            options.add("-cp");
            options.add(String.join(java.io.File.pathSeparator, classpath.stream().map(Path::toString).toList()));
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) fail("No Java compiler found: run with a JDK, not a JRE.");
        List<String> argv = new ArrayList<>(options);
        argv.addAll(files);
        int code = javac.run(null, null, null, argv.toArray(String[]::new));
        if (code != 0) fail("Compiling " + label + " failed.");
        System.out.println("compiled " + label + ": " + files.size() + " files");
    }

    static void packageJar() throws IOException {
        // Zip entries also store a DOS date and time, which Java derives from the
        // default time zone. Use UTC so every machine writes the same bytes.
        TimeZone zone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        try {
            writeJar();
        } finally {
            TimeZone.setDefault(zone);
        }
    }

    static void writeJar() throws IOException {
        Files.createDirectories(JAR.getParent());
        Manifest mf = new Manifest();
        Attributes a = mf.getMainAttributes();
        a.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        a.put(Attributes.Name.IMPLEMENTATION_TITLE, "ModLint Agent");
        a.put(Attributes.Name.IMPLEMENTATION_VERSION, VERSION);
        a.putValue("License", "GPL-3.0-only");
        a.putValue("Created-By", "tools/Build.java (JDK " + Runtime.version().feature() + ")");

        List<Path> files;
        try (Stream<Path> s = Files.walk(CLASSES)) {
            files = s.filter(Files::isRegularFile).sorted(Comparator.comparing(p -> CLASSES.relativize(p).toString().replace('\\', '/'))).toList();
        }
        try (OutputStream os = Files.newOutputStream(JAR); JarOutputStream jar = new JarOutputStream(os)) {
            put(jar, JarFile.MANIFEST_NAME, out -> mf.write(out));
            put(jar, "META-INF/LICENSE", out -> Files.copy(ROOT.resolve("LICENSE"), out));
            for (Path f : files) {
                put(jar, CLASSES.relativize(f).toString().replace('\\', '/'), out -> Files.copy(f, out));
            }
        }
        System.out.println("packaged " + ROOT.relativize(JAR) + " (" + Files.size(JAR) + " bytes)");
    }

    interface Writer {
        void write(OutputStream out) throws IOException;
    }

    static void put(JarOutputStream jar, String name, Writer body) throws IOException {
        JarEntry e = new JarEntry(name);
        e.setLastModifiedTime(ENTRY_TIME);
        jar.putNextEntry(e);
        body.write(jar);
        jar.closeEntry();
    }

    /** Size budget, Java 25 bytecode, and nothing in the jar but our own classes. */
    static void checkJar() throws IOException {
        long size = Files.size(JAR);
        if (size >= MAX_JAR_BYTES) fail("Jar is " + size + " bytes; the budget is under " + MAX_JAR_BYTES + ".");
        int classes = 0;
        try (JarFile jar = new JarFile(JAR.toFile())) {
            for (JarEntry e : jar.stream().toList()) {
                String n = e.getName();
                if (n.endsWith(".class")) {
                    if (!n.startsWith("com/modlint/agent/")) fail("Foreign class in jar: " + n);
                    try (InputStream in = jar.getInputStream(e)) {
                        byte[] head = in.readNBytes(8);
                        int major = ((head[6] & 0xff) << 8) | (head[7] & 0xff);
                        if (major != CLASS_MAJOR) fail(n + " has class version " + major + ", expected " + CLASS_MAJOR);
                    }
                    classes++;
                } else if (!n.startsWith("META-INF/") && !n.equals("manifest.json")) {
                    fail("Unexpected file in jar: " + n);
                }
            }
            if (jar.getEntry("manifest.json") == null) fail("manifest.json is missing from the jar.");
        }
        System.out.println("jar ok: " + size + " bytes (< " + MAX_JAR_BYTES + "), " + classes
                + " classes, all class version " + CLASS_MAJOR + " (Java " + JAVA_RELEASE + "), no bundled dependencies");
    }

    /** Runs the real jar's plugin class, with the stub server, against a local ModLint API. */
    static void localRun(String apiBase) throws Exception {
        Path server = BUILD.resolve("localrun/server");
        Files.createDirectories(server.resolve("mods"));
        Files.createDirectories(server.resolve("plugins/ModLintAgent"));
        Files.writeString(server.resolve("plugins/ModLintAgent/config.json"), "{\"apiBaseUrl\":\"" + apiBase + "\"}\n");
        // A fake panel UUID: the run checks it never leaves the process.
        String panelUuid = UUID.randomUUID().toString();
        int code = java(server, List.of(JAR, STUB_CLASSES, TEST_CLASSES), "com.modlint.agent.LocalRun",
                List.of(), List.of("P_SERVER_UUID=" + panelUuid, "P_SERVER_LOCATION=Local test node", "MODLINT_PANEL_UUID_CHECK=" + panelUuid));
        if (code != 0) fail("Local run failed.");
    }

    // ----- helpers -----

    static int java(Path cwd, List<Path> classpath, String main, List<String> args, List<String> env) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("-Dharness.serverVersion=0.8.1");
        cmd.add("-cp");
        cmd.add(String.join(java.io.File.pathSeparator, classpath.stream().map(Path::toString).toList()));
        cmd.add(main);
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(cwd.toFile()).inheritIO();
        for (String kv : env) {
            int eq = kv.indexOf('=');
            pb.environment().put(kv.substring(0, eq), kv.substring(eq + 1));
        }
        return pb.start().waitFor();
    }

    static void copyTree(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from)) return;
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : s.toList()) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(target);
                else Files.copy(p, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    static void fail(String message) {
        System.err.println("BUILD FAILED: " + message);
        System.exit(1);
    }
}
