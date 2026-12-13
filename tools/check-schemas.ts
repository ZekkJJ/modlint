// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
//
// Runs the payloads the Java tests wrote (build/schema-fixtures) through the
// ModLint API's own Zod schemas. It needs the API's schema module, which is not
// part of this repository:
//
//   bun tools/check-schemas.ts <the API's validation.ts> [fixtures dir]
//
// A payload passes when the schema accepts it AND returns it unchanged: no key
// dropped, no value trimmed, lowercased or defaulted. So everything the agent
// sends is stored exactly as sent.
import { readdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { isDeepStrictEqual } from "node:util";

const [validationPath, fixturesDir = "build/schema-fixtures"] = process.argv.slice(2);
if (!validationPath) {
  console.error("usage: bun tools/check-schemas.ts <the API's validation.ts> [fixtures dir]");
  process.exit(2);
}

const { bootSchema, heartbeatSchema } = await import(pathToFileURL(resolve(validationPath)).href);
const PANEL_UUID = "11111111-2222-3333-4444-555555555555"; // ReportsTest.PANEL_UUID

let failures = 0;
const fail = (msg: string) => {
  failures++;
  console.log(`  FAIL  ${msg}`);
};

const files = readdirSync(fixturesDir).filter((f) => f.endsWith(".json")).sort();
if (files.length === 0) fail(`no fixtures in ${fixturesDir}: run "java tools/Build.java" first`);

for (const file of files) {
  const schema = file.startsWith("boot-") ? bootSchema : file.startsWith("heartbeat-") ? heartbeatSchema : null;
  if (!schema) continue;
  const text = readFileSync(join(fixturesDir, file), "utf8");
  if (text.includes(PANEL_UUID)) fail(`${file}: contains the panel UUID value`);
  const input = JSON.parse(text);
  const keys = Object.keys(schema.shape);
  if (!isDeepStrictEqual(Object.keys(input), keys)) fail(`${file}: keys ${Object.keys(input)} differ from schema keys ${keys}`);
  const parsed = schema.safeParse(input);
  if (!parsed.success) {
    fail(`${file}: rejected: ${JSON.stringify(parsed.error.issues)}`);
    continue;
  }
  if (!isDeepStrictEqual(parsed.data, input)) {
    fail(`${file}: accepted but changed:\n    sent   ${JSON.stringify(input)}\n    stored ${JSON.stringify(parsed.data)}`);
    continue;
  }
  console.log(`  ok    ${file} (accepted unchanged)`);
}

// Controls: the schemas really do reject what the agent is careful never to send.
const boot = JSON.parse(readFileSync(join(fixturesDir, "boot-linux-panel.json"), "utf8"));
const beat = JSON.parse(readFileSync(join(fixturesDir, "heartbeat-normal.json"), "utf8"));
const controls: [string, unknown, unknown][] = [
  ["serverVersion with a space", bootSchema, { ...boot, serverVersion: "0.8.1 x" }],
  ["cpuModel with a control character", bootSchema, { ...boot, cpuModel: "A\u0007B" }],
  ["cpuModel over 128 characters", bootSchema, { ...boot, cpuModel: "x".repeat(129) }],
  ["cgroupRamMb of 0", bootSchema, { ...boot, cgroupRamMb: 0 }],
  ["more than 2000 mods", bootSchema, { ...boot, mods: Array(2001).fill(boot.mods[0]) }],
  ["heapUsedMb null", heartbeatSchema, { ...beat, heapUsedMb: null }],
  ["msptP50 as a string", heartbeatSchema, { ...beat, msptP50: "18" }],
  ["playerCount over 100000", heartbeatSchema, { ...beat, playerCount: 100_001 }],
];
for (const [label, schema, value] of controls) {
  if ((schema as typeof bootSchema).safeParse(value).success) fail(`control accepted: ${label}`);
  else console.log(`  ok    control rejected: ${label}`);
}

console.log(failures === 0 ? "schemas: all payloads match the API" : `schemas: ${failures} failure(s)`);
process.exit(failures === 0 ? 0 : 1);
