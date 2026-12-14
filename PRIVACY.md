# What ModLint Agent sends

ModLint Agent is off until a server operator runs `/modlint link`. Before that it opens no connection, starts no thread and reads no hardware file. This page lists every request it makes and every field in them. The code that builds each request is named, so you can check this page against it.

There are three requests, all to `https://api.modlint.com` (or the `apiBaseUrl` set in `config.json`). Plain `http://` is refused except for `127.0.0.1` and `localhost`. Redirects are never followed, so the token only goes to that host.

Every request carries these headers:

| Header | Value |
| --- | --- |
| `User-Agent` | `ModLintAgent/<version>`, for example `ModLintAgent/0.1.0` |
| `Accept` | `application/json` |

## 1. Link: `POST /v1/agent/register`

**When:** once, when an operator runs `/modlint link` on a server that is not linked.

**Sent:** no body and no token. ([`ApiClient.register`](src/main/java/com/modlint/agent/ApiClient.java))

**Received:** `serverId`, `apiToken`, `claimCode`, `claimUrl` and `claimExpiresAt`. The agent saves all of them except `claimCode` (which is part of `claimUrl`) to `plugins/ModLintAgent/config.json`. The claim link goes to the console and to whoever ran the command. It points at the ModLint site (`https://www.modlint.com/claim/...`), and the agent prints it exactly as the API returns it. It lets one ModLint account claim the server within 15 minutes.

## 2. Boot report: `POST /v1/agent/boot`

**When:** right after linking, and then 15 seconds after each server start while linked. The delay lets other plugins finish loading.

**Headers:** `Authorization: Bearer <apiToken>`, `Content-Type: application/json`, `Content-Encoding: gzip`.

**Body:** these eight fields and nothing else. ([`BootReport.toJson`](src/main/java/com/modlint/agent/BootReport.java))

| Field | Type | Where it comes from |
| --- | --- | --- |
| `serverVersion` | text | The server build as the server reports it, for example `0.8.1`. If the server does not say, or the value has characters other than letters, digits and `.+_-`, it is `unknown`. |
| `javaVersion` | integer | The Java feature version the server runs on, for example `25`. |
| `cpuModel` | text or null | Linux only: the first `model name` line of `/proc/cpuinfo`, for example `AMD EPYC 7763 64-Core Processor`. Arm servers print no model name, so four Arm Neoverse cores are named from their part number. Anything else, and every non-Linux system, is null. |
| `cgroupRamMb` | integer or null | Linux only: the container's memory limit in MB, from cgroup v2 `memory.max`, else cgroup v1 `memory.limit_in_bytes`. With no limit it is null. |
| `jvmXmxMb` | integer or null | The Java heap limit in MB (`Runtime.maxMemory()`). If there is no limit it is null. |
| `isManagedPanel` | true or false | Whether the environment variable `P_SERVER_UUID` exists. Pterodactyl-style panels set it. **Only its presence is checked; its value is never read past that check, stored or sent.** |
| `panelLocation` | text or null | The environment variable `P_SERVER_LOCATION`, which such panels set to the node's location label. Null when it is not set. |
| `mods` | list | One entry per mod file, as described below. |

Each `mods` entry has four fields:

| Field | Type | Where it comes from |
| --- | --- | --- |
| `sha256` | 64 hex characters | SHA-256 of the file's bytes. |
| `id` | text or null | `Group:Name` from the `manifest.json` inside the file, or just `Name`. Null when there is no readable manifest. |
| `version` | text or null | `Version` from the same manifest. |
| `load` | text or null | How the server loaded the file, as the server itself reports it (since 0.2.0; see below). |

`load` is one of these words, or null when the agent can't tell:

| Value | Meaning |
| --- | --- |
| `enabled` | A plugin from this file is running. |
| `failed` | A plugin from this file is in the server's failed state. The server only keeps running after a plugin fails when started with `--ignore-broken-mods`. On Hytale 0.8.1, a plugin whose setup fails is then dropped from the server's plugin list, so it shows as `not-loaded`, not `failed`. |
| `disabled` | A plugin from this file is turned off, or the server config sets the mod to `enabled: false`. |
| `not-loaded` | The file names a plugin class (`Main` in its manifest), but no plugin from it is running or listed: its manifest was rejected, it failed to load or set up, or it was skipped. |
| `pack` | The file has no plugin class and is registered as an asset pack. Registered does not mean every asset in it loaded: with `--ignore-broken-mods`, a pack whose assets fail to load stays registered. |

Only that word is sent. **No error message, stack trace, class name or log line is sent.** The agent reads the state from the server's plugin list, its asset pack list and its mod config ([`HytaleProbe.loadView`](src/main/java/com/modlint/agent/hytale/HytaleProbe.java), [`LoadView`](src/main/java/com/modlint/agent/collect/LoadView.java)). It reads the manifest's `Main` only to know whether the file is meant to be a plugin, and does not keep or send the class name.

What ModLint does with `load`: it is stored with the server's mod list and replaced by each boot report. ModLint also counts it per server build and per file (by its `sha256`) across claimed servers that reported in the last 30 days, and shows only those counts: how many servers loaded the file, how many reported it failed or not loaded, how many registered it as an asset pack, and the UTC day of the newest report. `pack` is counted apart as registered, not loaded, because a pack can stay registered when its assets failed to load. Unclaimed servers are not counted. No server, network or owner is shown next to a mod. The counts are worked out from the stored mod lists, so a deleted server drops out of them.

The API also accepts two optional fields per mod that this agent does not send: a failure stage and a count of SEVERE log records. The agent leaves them out because the server does not say in which stage a plugin failed, and log records cannot be reliably tied to one mod.

The mod files are every `.jar` and `.zip` directly inside the server's `mods/` folder, plus the jar of any other loaded plugin. Two files are left out: ModLint Agent's own jar and the server jar. A file in `mods/` that the server has disabled, or that failed to load, is still listed, with its `load` value. **File names and paths are not sent.** The agent only opens the files as zip archives. It loads no class from them and touches no gameplay hook. ([`ModScanner`](src/main/java/com/modlint/agent/collect/ModScanner.java))

Text values are trimmed, and control characters are removed. A value that is still too long (128 characters for the CPU and mod id, 64 for the rest) becomes null rather than being cut.

## 3. Heartbeat: `POST /v1/agent/heartbeat`

**When:** every 5 minutes while linked, starting 5 minutes after the server starts or links.

**Headers:** same as the boot report.

**Body:** these five fields and nothing else. ([`HeartbeatReport.toJson`](src/main/java/com/modlint/agent/HeartbeatReport.java))

| Field | Type | Where it comes from |
| --- | --- | --- |
| `heapUsedMb` | integer | Java heap in use, in MB, at the moment of the sample. |
| `heapMaxMb` | integer | Java heap limit, in MB. |
| `msptP50` | number or null | Median tick time in milliseconds over the last 5 minutes, all worlds pooled. |
| `msptP95` | number or null | 95th percentile tick time, same window. |
| `playerCount` | integer or null | How many players are online. A number only: no names, UUIDs or addresses. |

When the tick times or the player count are unknown, for example because the server build does not expose them, they are sent as null rather than as a made-up value. Only when the heap limit is unknown is the heartbeat skipped. A heartbeat that fails (timeout after 5 seconds, error, rate limit) is dropped. It is not retried and nothing is printed; `/modlint status` shows the last outcome.

## Update check: no extra request

The agent never asks anyone for updates on its own. The API's answers to the boot report and the heartbeat may include one more field, `latestAgent`: the version number of the newest ModLint Agent release and a link to its GitHub release page. ModLint's API looks that up on GitHub; the agent itself only ever talks to the API host above. It never contacts GitHub, and never downloads or installs anything. ([`UpdateNotice`](src/main/java/com/modlint/agent/UpdateNotice.java))

If that version is newer than the one running, the agent logs one line, once per new version for as long as the server runs, and `/modlint status` shows it. The version must be plain `MAJOR.MINOR.PATCH`. The link is printed only when it is exactly this project's release page for that version (`https://github.com/ZekkJJ/modlint/releases/tag/v<version>` or `.../releases/tag/agent-v<version>`) or its latest-release page; otherwise only the version is shown. Any other value is ignored. Updating stays your choice: download the jar from the release page, check it against its `.sha256` file, replace the old jar and restart.

## What the API derives from the connection

Like any server, the API sees the address each request comes from. ModLint documents its handling as follows:

- The address is used to rate-limit `/modlint link` (5 per hour) and, on the boot report, to look up the network: ASN, ASN organization, country code, and the root domain of the reverse DNS name (for example `hostbrand.com`).
- Those derived values are stored. The address itself is not stored or logged.

## Never sent

- Player names, UUIDs, addresses, chat or any per-player data.
- World, chunk or entity data.
- The server's name, MOTD, port, configuration files, logs or command history.
- The value of `P_SERVER_UUID`, any other environment variable, the host name, or any file name or path.
- The token, except in the `Authorization` header to the configured API host. The console and `/modlint status` never show it.

## Stored on your server

`plugins/ModLintAgent/config.json`, written only by `/modlint link` and `/modlint unlink`:

| Key | Meaning |
| --- | --- |
| `apiBaseUrl` | Only if you set it, to test against another API instance. |
| `serverId` | The id ModLint gave this server. |
| `apiToken` | The secret that authenticates this server. On Linux and macOS the file is readable by its owner only. |
| `claimUrl`, `claimExpiresAt` | The claim link and when it stops working (Unix seconds). |
| `linkedAt` | When the server was linked (Unix seconds). |

## Stopping

- `/modlint unlink` stops all sending at once and deletes `serverId`, `apiToken` and the claim link from `config.json`. It does not delete what ModLint already received; see below.
- Removing the jar does the same on the next restart. The token then stays in `config.json` until you delete the file.

## Deleting your data on ModLint

- **Claimed server:** its owner can press **Unlink server** on the ModLint dashboard. That deletes the server record, its mod list and all its heartbeats at once, and the token stops working. The agent then stops sending and logs one line; run `/modlint unlink` to remove the dead token from `config.json`.
- **Unclaimed server:** deleted automatically 24 hours after its claim link expires.

## What ModLint keeps

Per the API's documented retention:

- Raw heartbeats: 48 hours.
- Hourly summaries (average and 95th percentile heap, 95th percentile tick time, peak players): 30 days.
- A linked server that nobody claims is deleted 24 hours after its claim link expires.
- Hardware and the mod list, including each mod's `load`, are replaced by each boot report.
- Per-file load counts cover the last 30 days of boot reports from claimed servers, and contain no server, network or owner.
