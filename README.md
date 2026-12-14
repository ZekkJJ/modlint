# ModLint Agent

An opt-in Hytale server plugin that connects a server to [ModLint](https://www.modlint.com). Once an operator links it, it reports the server's hardware, its mod list and a small performance sample every 5 minutes. ModLint uses these to check mod compatibility and to show measured hardware per host.

- **Off by default.** Until someone runs `/modlint link`, the agent makes no network request and starts no thread. On start it logs one line: `Run /modlint link to connect this server to ModLint.`
- **Small.** One jar of about 80 KB, Java 25 bytecode, no bundled libraries. HTTP is `java.net.http`.
- **No gameplay hooks.** No event listener, no world or entity access, no packets. It reads `/proc`, `/sys/fs/cgroup`, two environment variables, the JVM's heap figures, the server's player count and tick times, and the mod files as zip archives.
- **One host.** It talks only to `https://api.modlint.com`. It never downloads or installs anything, updates included.
- **Everything it sends is listed in [PRIVACY.md](PRIVACY.md)**, with a one-page summary in [TELEMETRY.md](TELEMETRY.md).

Licensed under the GNU General Public License v3.0 ([LICENSE](LICENSE)).

## Install

1. Download `modlint-agent-<version>.jar` and its `.sha256` file from [Releases](https://github.com/ZekkJJ/modlint/releases), or build the jar yourself (below). Check it with `sha256sum -c modlint-agent-<version>.jar.sha256`.
2. Put the jar in the server's `mods/` folder and restart.
3. From the console (or as an operator), run `/modlint link`.
4. Open the claim link it prints within 15 minutes and sign in to ModLint to claim the server.

| Command | What it does |
| --- | --- |
| `/modlint link` | Registers the server with ModLint, saves the token to `plugins/ModLintAgent/config.json`, prints the claim link, sends the boot report and starts the 5-minute heartbeat. |
| `/modlint status` | Shows whether the server is linked, the claim link while it is valid, what the last boot report and heartbeat contained (including how many mods loaded, failed or were skipped), and a newer release if there is one. Never shows the token. |
| `/modlint unlink` | Stops all sending and deletes the token and server id from `config.json`. To delete what ModLint already stored, the server's owner uses **Unlink server** on the ModLint dashboard. |

The console can always run these. A player needs the command's permission node; operators have it.

To test against another API instance, add `"apiBaseUrl": "http://127.0.0.1:8787"` to `config.json` before linking. Plain `http://` works only for `127.0.0.1` and `localhost`.

## Updates

The agent tells you about new releases but never installs them. ModLint's API adds the newest release's version and link to its answers to the boot report and heartbeat; the agent makes no request of its own for this. When a newer version shows up, the console gets one line per new version and `/modlint status` shows it. A version that is not plain `MAJOR.MINOR.PATCH` is ignored, and a link is printed only when it is this repository's release page for that version. To update, download the new jar from Releases, check its SHA-256 and replace the old jar.

## Build

The only requirement is JDK 25.

```sh
java tools/Build.java
```

This compiles, runs the unit tests, packages `build/libs/modlint-agent-<version>.jar` and checks the jar: under 100 KB, every class at version 69 (Java 25), and nothing but `com/modlint/agent` classes, `manifest.json` and `META-INF`. The build uses fixed entry times written in UTC, so the same sources give the same jar on any machine. To check a release, build its tag and compare: `git checkout v0.1.0`, then `java -Duser.timezone=UTC tools/Build.java` (the flag is needed for v0.1.0, whose build still used local time, and is harmless later), then `sha256sum build/libs/modlint-agent-0.1.0.jar` must match the release's `.sha256` file.

The version comes from `Version` in `src/main/resources/manifest.json`; the build fails if `Agent.VERSION` says something else. `java tools/Build.java version` prints it.

Hytale's server API is not published. The plugin compiles against `src/stubs`: copies of the few server classes it uses, with signatures taken from an index of the real server jars. The stubs are never put in the jar.

## Releases

[CI](.github/workflows/ci.yml) builds and tests every push and pull request with JDK 25. Pushing a tag `vX.Y.Z` that matches the manifest version also publishes a GitHub release with the jar and its `.sha256` file. The workflow only has write access in that release job, uses no repository secrets, and pins every action to a commit.

## Optional checks against the ModLint API

Two more checks use code that is not in this repository: the ModLint API's request schemas, and ModLint's class scanner with its indexes of real server builds. They run with [Bun](https://bun.sh). Without them, the unit tests above are the full check.

**Payloads match the API's schemas.** The unit tests write boot and heartbeat payloads for several machines (Linux panel container, bare Windows, Arm with cgroup v1 on Java 27, hostile strings, unknown tick times) to `build/schema-fixtures`. This script runs them through the API's own Zod schemas. Each payload must be accepted and come back unchanged, and a set of deliberately bad payloads must be rejected:

```sh
bun tools/check-schemas.ts <the API's validation.ts>
```

**Every server API call exists in real builds.** This script runs the class scanner over the built jar, comparing each Hytale class, method and field it references with the indexes of server 0.8.1 (Java 25) and 0.9.0-pre.1.1 (Java 27):

```sh
bun tools/api-check.ts <scanner index.ts> build/libs/modlint-agent-<version>.jar <0.8.1 index.json> <0.9.0-pre.1.1 index.json>
```

Both builds give 65 references checked, 0 errors, verdict Compatible. One reference is "unverifiable": `HytaleLogger.Api.log(String)`, which the server inherits from the Flogger library, outside the indexed namespace.

**Local run.** With a ModLint API instance running locally:

```sh
java tools/Build.java localrun http://127.0.0.1:8787
```

This loads the plugin class from the built jar, calls `setup()` and `start()` the way the server does, and runs `/modlint status`, `link`, `status` and `unlink` from a fake console. It uses three fake mods, two fake worlds and a fake panel environment. It checks that:

- nothing starts before the link;
- the token is saved;
- the boot report and a heartbeat are accepted;
- a second heartbeat inside 4 minutes is refused and dropped;
- unlink deletes the token and leaves no thread behind.

The stub server cannot check how the real server dispatches commands or prints messages; see the next section.

## Tested on a real server

Version 0.1.0 ran on a Hytale 0.8.1 dedicated server on Linux (Java 25, 3 GB container). Confirmed there:

- Plugin lifecycle: the one-argument constructor, commands registered in `setup()`, `start()` and `shutdown()`.
- `/modlint link`, `status` and `unlink` from the console, with all their output.
- `ManifestUtil.getVersion()` returns the build string (`0.8.1`).
- The CPU model, the container's memory limit and the heap limit are read correctly.
- The mod folder is scanned and the agent leaves its own jar out; api.modlint.com accepts the boot report.
- Tick times: an idle world gave a median of 0.83 ms and a 95th percentile of 2.0 ms, so `getBufferedTickLengthMetricSet()` holds nanoseconds per tick as assumed. The player count read 0.
- Unlink deletes the token from `config.json`, and the agent's thread stops.

Version 0.2.0 ran on the same kind of server, started with `--ignore-broken-mods` and eight mod files. All eight got a load status:

- Plugins that started read `enabled`, including one pulled in as a dependency.
- A mod set to `Enabled: false` in the server config read `disabled`, so `getModConfig()` matches the `Group:Name` id.
- Two plugins whose manifests the server rejected read `not-loaded`.
- An asset-only pack read `pack`.

Two limits showed up, and [PRIVACY.md](PRIVACY.md) states both:

- A plugin whose setup failed is dropped from `getPlugins()` before the boot report, so it read `not-loaded` instead of `failed`. Both are failures; only the word differs.
- An asset-only pack whose assets failed to load stays in `getAssetPacks()`, so it read `pack`. Without `--ignore-broken-mods`, such a failure stops the server instead.

## Not yet confirmed

Uses of the server API that could not be confirmed when the code was written are marked `// VERIFY:`. Most are in [`HytaleProbe`](src/main/java/com/modlint/agent/hytale/HytaleProbe.java) and [`ModLintCommand`](src/main/java/com/modlint/agent/hytale/ModLintCommand.java). The signatures match indexes of the real server jars; these behaviors are still open:

- Commands run by players: they need the command's generated permission node, and operators hold it.
- `Message.link(url)` makes the claim link clickable in chat (the test had no game client).
- `Universe.getPlayerCount()` counts players in every world (only 0 players were seen).
- The `id` and `version` read from real third-party mods: `manifest.json` keys are PascalCase, and `"ServerVersion": ">=0.8.0"` also accepts the 0.9.0 pre-release.
- Server 0.9.0-pre.1.1 (Java 27): the signatures match its index, but it has not been run.
- Per-mod load status: whether a plugin that fails in `start()` stays in `getPlugins()` with state `FAILED`, and how a plugin turned off at runtime is listed.
- `config.json` lives at one fixed place, `plugins/ModLintAgent/`, rather than the plugin's own data folder.
- The Arm Neoverse part numbers in [`CpuInfo`](src/main/java/com/modlint/agent/collect/CpuInfo.java).

## Layout

| Path | What |
| --- | --- |
| `src/main/java/com/modlint/agent` | The agent: config, HTTP client, scheduling, the two reports, the update notice. No Hytale types. |
| `src/main/java/com/modlint/agent/collect` | Parsers for `/proc/cpuinfo`, cgroups, panel variables and mod archives; tick percentiles. |
| `src/main/java/com/modlint/agent/hytale` | The plugin class, `/modlint` and every Hytale API call. |
| `src/main/resources/manifest.json` | The Hytale plugin manifest, and the one place the version is set. |
| `src/stubs` | Compile-time copies of the Hytale classes used. Not shipped. |
| `src/test` | Unit tests, a fake API, and the local-run harness. |
| `tools` | The build and the two optional Bun checks. |
| `.github/workflows` | CI and releases. |
