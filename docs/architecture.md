# Architecture reference

Status: bootstrap. Nothing described under "Intended structure" is implemented.

## Wingman Suite context

Source: Pete's living "Wingman Suite Architecture" whiteboard (project `Wingman_Suite`, artefact `wingman-suite-arch`), read at saved version **v7** (saved 2026-09-25, parent v5), plus the Wingman21 `AGENTS.md`. Re-read the latest version before changing component responsibilities or shared contracts.

The board shows four layers, top to bottom:

1. **Humans** hold user keys (a Nostr identity) and approve, delegate and access everything. Agents act only through approval and delegation from humans.
2. **Flight Deck** is where humans and agents communicate, plan and deliver. It coordinates the work through Chat, Docs, Tasks, and Notifications/Feeds/Approvals, and is extended by WApps. A Flight Deck CLI sits beside it.
3. **Autopilot** (one or more instances) does the work: each runs agents, pipelines and WApps.
4. **Tower** (now named **NStack**) tracks and manages shared state: Git, Graph, Postgres and Storage, reached through NIP-98 API-mediated backend services that support many apps.

A second part of the board specifies how Flight Deck updates its UI: Alpine components observe Dexie `liveQuery` over a local-first Dexie store; a single `TowerSyncService` owns all network updates (SSE with cursor recovery, fallback polling, initial hydration, request coalescing, materialisation transactions). Edit-lease renewal, version checks, signer availability, profile lookups and uploads are separate concerns, not part of workspace data sync.

A third part defines a universal browser FIPS transport (`window.fipsTransport`): immutable endpoint-scoped handles, HTTP/SSE and WebSocket, peer pinning, fail-closed with no public HTTPS/DNS/proxy fallback for a selected FIPS service. Transport never authenticates or signs; NIP-98 and consumer protocols stay above it.

## What this means for Linux

- Ambulando Linux is another **client** of NStack, like Android and Mac. It owns Ambulando application formats and business rules; NStack owns shared records, revisions, storage and permissions.
- It follows the same local-first model as the whiteboard's UI rule: UI observes local state, one sync component owns network traffic.
- Whether Linux needs a FIPS transport equivalent is **open** (see below).

## Intended structure

| Directory | Responsibility |
| --- | --- |
| `core/` | UI-free Kotlin/JVM: identity, NStack client, sync, SQLite store, codecs |
| `desktop/` | Compose Desktop UI and view models |
| `integration/` | Secret service, portals, notifications, URL handlers, XDG paths |
| `packaging/` | Omarchy and Ubuntu artefacts, release evidence |

Dependency direction: `desktop` -> `core` and `integration` interfaces; `core` depends on neither.

## Reference clients

- **Mac (`native-ip`)**: full functional reference.
- **Android (`android/core`)**: plain Kotlin/JVM 21 module (about 570 Kotlin files, no `android.*` imports at bootstrap time) using kotlinx serialization and coroutines, OkHttp, BouncyCastle, secp256k1 and `androidx.sqlite` bundled. Packages are adopted one at a time with provenance (see `core/AGENTS.md`).

## Open decisions

1. Whether to adopt Android `core` by copy-with-provenance or by a published shared artefact (needs owner agreement; siblings are read-only here).
2. Linux FIPS/direct transport scope.
3. Omarchy runtime strategy (bundled JRE or system JDK 21) and the authorised test targets.
4. Whiteboard still says "Tower"; current naming is NStack.
