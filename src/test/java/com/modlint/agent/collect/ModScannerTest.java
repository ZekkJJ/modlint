// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.collect;

import static com.modlint.agent.testkit.Assert.eq;
import static com.modlint.agent.testkit.Assert.isNull;
import static com.modlint.agent.testkit.Assert.isTrue;

import com.modlint.agent.collect.ModScanner.ModFile;
import com.modlint.agent.testkit.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

public class ModScannerTest {
    public void testHashAndManifest() throws Exception {
        Path dir = Files.createTempDirectory("modscan");
        Path jar = TestJars.write(dir.resolve("CoolMod-1.2.0.jar"), TestJars.manifest("Example", "CoolMod", "1.2.0"));
        ModFile m = ModScanner.describe(jar);
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        eq(expected, m.sha256());
        eq(64, m.sha256().length());
        eq("Example:CoolMod", m.id());
        eq("1.2.0", m.version());
        eq("CoolMod-1.2.0.jar", m.fileName());
    }

    public void testMissingOrBrokenManifestKeepsTheHash() throws Exception {
        Path dir = Files.createTempDirectory("modscan");
        ModFile none = ModScanner.describe(TestJars.write(dir.resolve("a.jar"), null));
        isNull(none.id());
        isNull(none.version());
        eq(64, none.sha256().length());
        ModFile broken = ModScanner.describe(TestJars.write(dir.resolve("b.jar"), "{not json"));
        isNull(broken.id());
        ModFile notZip = ModScanner.describe(Files.writeString(dir.resolve("c.jar"), "plain text"));
        isNull(notZip.id());
        eq(64, notZip.sha256().length());
    }

    public void testManifestFields() {
        eq("Solo", ModScanner.parseManifest("{\"Name\":\"Solo\"}").id());
        isNull(ModScanner.parseManifest("{\"Group\":\"OnlyGroup\"}").id());
        isNull(ModScanner.parseManifest("{\"Name\":\"N\",\"Version\":1.5}").version()); // not text: unknown
        isNull(ModScanner.parseManifest("{\"Name\":\"" + "n".repeat(129) + "\"}").id());
        eq("G:N", ModScanner.parseManifest("\uFEFF{\"Group\":\" G \",\"Name\":\"N\"}").id());
        isNull(ModScanner.parseManifest("[1,2]").id());
    }

    public void testSelectFiltersDedupesExcludesAndSorts() throws Exception {
        Path dir = Files.createTempDirectory("modscan");
        Path b = TestJars.write(dir.resolve("b.jar"), null);
        Path a = TestJars.write(dir.resolve("A.zip"), null);
        Path self = TestJars.write(dir.resolve("ModLintAgent.jar"), null);
        Path txt = Files.writeString(dir.resolve("notes.txt"), "x");
        Files.createDirectories(dir.resolve("folder.jar"));
        List<Path> picked = ModScanner.select(
                List.of(b, a, self, txt, dir.resolve("folder.jar"), dir.resolve("missing.jar"), dir.resolve("./b.jar")),
                List.of(self));
        eq(List.of(a.toAbsolutePath().normalize(), b.toAbsolutePath().normalize()), picked);
    }

    public void testListArchives() throws Exception {
        Path dir = Files.createTempDirectory("modscan");
        TestJars.write(dir.resolve("one.jar"), null);
        TestJars.write(dir.resolve("pack.ZIP"), null);
        Files.writeString(dir.resolve("readme.md"), "x");
        eq(2, ModScanner.listArchives(dir).size());
        eq(0, ModScanner.listArchives(dir.resolve("nope")).size());
        eq(0, ModScanner.listArchives(null).size());
    }

    public void testUnreadableFileIsSkipped() throws Exception {
        Path dir = Files.createTempDirectory("modscan");
        Path good = TestJars.write(dir.resolve("good.jar"), null);
        List<ModFile> out = ModScanner.describeAll(List.of(good, dir.resolve("gone.jar")));
        eq(1, out.size());
        isTrue("kept the readable one", out.get(0).fileName().equals("good.jar"));
    }

    public void testMainClassIsOnlyAFlag() {
        isTrue("Main set", ModScanner.parseManifest(TestJars.manifest("G", "N", "1.0.0")).hasMain());
        isTrue("no Main", !ModScanner.parseManifest("{\"Name\":\"N\"}").hasMain());
        isTrue("blank Main", !ModScanner.parseManifest("{\"Name\":\"N\",\"Main\":\" \"}").hasMain());
        isTrue("Main not text", !ModScanner.parseManifest("{\"Name\":\"N\",\"Main\":1}").hasMain());
        isTrue("broken JSON", !ModScanner.parseManifest("{").hasMain());
    }
}
