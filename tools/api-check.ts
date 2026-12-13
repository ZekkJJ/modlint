// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
//
// Checks every Hytale class, method and field the built jar references against
// API indexes of real server builds, with ModLint's class scanner (not part of
// this repository):
//
//   bun tools/api-check.ts <scanner index.ts> <jar> <api-index.json>...
//
// The jar is compiled against stubs (src/stubs); this is what proves the stubs
// match the real server. Any MISSING_* or SIGNATURE_CHANGED error fails the run.
import { readFileSync } from "node:fs";
import { basename, resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { inflateRawSync } from "node:zlib";

const [scanPath, jarPath, ...indexPaths] = process.argv.slice(2);
if (!scanPath || !jarPath || indexPaths.length === 0) {
  console.error("usage: bun tools/api-check.ts <scanner index.ts> <jar> <api-index.json>...");
  process.exit(2);
}

const scan = await import(pathToFileURL(resolve(scanPath)).href);
const inflate = (data: Uint8Array) => new Uint8Array(inflateRawSync(data));
const fp = await scan.fingerprintArchive(scan.bytesSource(new Uint8Array(readFileSync(jarPath))), {
  fileName: basename(jarPath),
  inflate,
});

console.log(`${basename(jarPath)}: manifest ${fp.manifest ? `${fp.manifest.group}:${fp.manifest.name} ${fp.manifest.version}, Main ${fp.manifest.main}` : `missing (${fp.manifestError})`}`);
console.log(`  early plugin: ${fp.isEarlyPlugin ? `yes (${fp.earlyReasons.join("; ")})` : "no"}`);

let errors = 0;
for (const path of indexPaths) {
  const index = scan.apiIndexFromJson(JSON.parse(readFileSync(path, "utf8")));
  const result = scan.compareFingerprint(fp, index, { runtimeClassMajor: index.server.classMajor });
  const verdict = scan.evaluate({ fingerprint: fp, result, declaredCompatible: true, target: index.server.version });
  console.log(`server ${index.server.version} (class ${index.server.classMajor}): ${result.checked} references checked, `
    + `${result.errors} errors, ${result.warnings} warnings, ${result.unverifiable} unverifiable -> ${verdict.label}`);
  for (const issue of result.issues) {
    console.log(`  ${issue.severity.toUpperCase()} ${issue.code} ${issue.owner}${issue.member ? "." + issue.member : ""}: ${issue.message}`);
  }
  errors += result.errors;
}
if (!fp.manifest) errors++;
process.exit(errors === 0 ? 0 : 1);
