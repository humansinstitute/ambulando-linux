# Architecture reference

Status: M1A. The application shell, its tests and the source installer exist. NStack connection, sync and every data screen are not implemented yet (see `docs/parity-register.md`).

## Wingman Suite context

Source: Pete's living "Wingman Suite Architecture" whiteboard (project `Wingman_Suite`, artefact `wingman-suite-arch`), read at saved version **v7** (saved 2026-09-25, parent v5), plus the Wingman21 `AGENTS.md`. Re-read the latest version before changing component responsibilities or shared contracts.

Re-verified on 2026-12-17 before M1A design. The Artifact WApp catalogue still lists v7 as the latest saved version: v6 is a retired HTML page, and there is no later version or pending draft. A fresh extraction of the v7 scene (49 text elements, 8 arrows) matches this summary. The hosted pages need a signed-in session, so the hosted copy could not be compared byte for byte.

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

## Structure (M1A)

| Module | Responsibility | State |
| --- | --- | --- |
| `core/` | UI-free Kotlin/JVM: shell state and reducer, routes, keymap, preferences codec, diagnostics model, build identity. Later: identity, NStack client, sync, SQLite store, through Android `core` (see `docs/android-core-reuse.md`) | Shell logic implemented |
| `integration/` | XDG paths, platform and session probe, XDG portal colour scheme, preferences file. Later: Secret Service, notifications, URL handler | First adapters implemented, tested with fakes |
| `desktop/` | Compose Desktop window, theme, navigation strip, sidebar, Home, section, Settings and Diagnostics screens | Implemented, tested offscreen |
| `packaging/linux/` | `install.sh` and `update.sh` that build on the target, launcher, desktop entry, icons | Implemented, smoke-tested in isolation |

Dependency direction: `desktop` -> `core` and `integration`; `integration` -> `core`; `core` depends on neither.

State flows one way. `AppController` holds a `StateFlow<ShellState>`; composables observe it and send `ShellCommand`s; `ShellReducer` (pure, in `core`) produces the next state. Preference saves, the portal read and diagnostics gathering run on the IO dispatcher. The UI renders local state only and never waits for them. M1B adds the sync engine on the same principle: one component owns network traffic, and screens observe the local SQLite store.

## Reference clients

- **Mac (`native-ip`)**: full functional reference.
- **Android (`android/core`)**: plain Kotlin/JVM 21 module (311 main and 259 test Kotlin files at commit `16fb19f6`; no `android.*` imports) using kotlinx serialization and coroutines, OkHttp, BouncyCastle, secp256k1 and bundled `androidx.sqlite`. Consumed read-only as a pinned dependency, never copied (see `docs/android-core-reuse.md`).

## Open decisions

1. **Android `core` pin mechanism:** a `git archive` snapshot or a pinned submodule, or later a published artefact. Read-only pinned consumption is decided; the mechanism needs the Android owner's agreement (see `docs/android-core-reuse.md`).
2. Linux FIPS/direct transport scope.
3. **Runtime strategy:** M1A bundles a Java 21 runtime that `jlink` builds on the target (`:desktop:linuxAppImage`). Distro packages (Arch for Omarchy, then `.deb`) may choose differently.
4. **Authorised test targets:** none is in the inventory yet. Omarchy and Ubuntu desktop verification is blocked until one is.
5. **Native Wayland:** the app runs through XWayland. Native Wayland is M1C work.
6. The whiteboard still says "Tower"; current naming is NStack.
