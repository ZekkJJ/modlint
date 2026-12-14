# ModLint Agent telemetry at a glance

Nothing is sent until an operator runs `/modlint link`. After that the agent makes three kinds of request, all to `https://api.modlint.com`. This page lists every field; [PRIVACY.md](PRIVACY.md) says where each value comes from, how long ModLint keeps it and how to delete it.

## Requests

| Request | When | Body |
| --- | --- | --- |
| `POST /v1/agent/register` | Once, on `/modlint link` | None, and no token |
| `POST /v1/agent/boot` | Right after linking, then 15 s after each server start | Boot report, gzip |
| `POST /v1/agent/heartbeat` | Every 5 minutes while linked | Heartbeat, gzip |

Headers: `User-Agent: ModLintAgent/<version>` and `Accept: application/json` on every request; `Authorization: Bearer <token>`, `Content-Type: application/json` and `Content-Encoding: gzip` on the boot report and heartbeat.

## Boot report (8 fields)

| Field | Value |
| --- | --- |
| `serverVersion` | Server build, for example `0.8.1`, or `unknown` |
| `javaVersion` | Java feature version, for example `25` |
| `cpuModel` | CPU model name from `/proc/cpuinfo`, or null |
| `cgroupRamMb` | Container memory limit in MB, or null |
| `jvmXmxMb` | Java heap limit in MB, or null |
| `isManagedPanel` | Whether `P_SERVER_UUID` is set (true or false; its value is never sent) |
| `panelLocation` | `P_SERVER_LOCATION`, the panel's node location label, or null |
| `mods` | One entry per mod file: `sha256` of the file, `id` (`Group:Name` from its manifest), `version`, and `load`: `enabled`, `failed`, `disabled`, `not-loaded` or `pack` (since 0.2.0). Each of id, version and load is null when unknown |

## Heartbeat (5 fields)

| Field | Value |
| --- | --- |
| `heapUsedMb` | Java heap in use, MB |
| `heapMaxMb` | Java heap limit, MB |
| `msptP50` | Median tick time over the last 5 minutes, ms, or null |
| `msptP95` | 95th percentile tick time, same window, ms, or null |
| `playerCount` | Number of players online, or null |

## What ModLint does with `load`

Stored with the server's mod list, replaced by each boot report, and counted per server build and per file (`sha256`) across claimed servers that reported in the last 30 days. Only the counts are shown (loaded, failed or not loaded, registered as a pack, last day seen; `pack` counts as registered, not loaded), never which server, network or owner sent them. [PRIVACY.md](PRIVACY.md) has the details.

The API also accepts a failure stage and a SEVERE log count per mod. This agent sends neither.

## Update check

No extra request. The API's answers may include `latestAgent` (a version and a release link), which the agent only displays. It never contacts GitHub and never downloads anything.

## Never sent

- Player names, UUIDs, IP addresses, chat or any other per-player data.
- World, chunk or entity data.
- The server's name, MOTD, port, configuration, logs or command history.
- Mod file names or any path; the value of `P_SERVER_UUID` or any other environment variable; the host name.
- Why a mod failed: no error message, stack trace, class name or log line. Only the `load` word.
- Any IP address: no request body contains one. Like any server, the API sees the address the connection comes from; PRIVACY.md says what ModLint does with it.
