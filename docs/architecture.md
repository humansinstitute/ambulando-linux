# Architecture reference

Status: M1B (build 3), with M1C (build 4) integrated locally: HTML artefacts in a separate sandboxed viewer process and read-only Autopilot status (below). M2 (provisional build 5, local) adds the desktop workspace: conversation tabs, a thread panel, resizable panes, a command palette and per-account workspace layout restoration (`docs/desktop-workspace.md`). The shell, a keyring-backed identity, sign-in to an NStack server, workspace, scope and channel navigation, chat (read, send, threads, live updates, restart restoration) and an immediate full-screen Lock exist. They are tested against an in-process NStack fixture and a disposable local NStack, and the keyring and lock screen in an Ubuntu 24.04 sway VM. Nothing has been verified on Omarchy (see `docs/parity-register.md`).

## Wingman Suite context

Source: Pete's living "Wingman Suite Architecture" whiteboard (project `Wingman_Suite`, artefact `wingman-suite-arch`), read at saved version **v7** (saved 2026-09-25, parent v5), plus the Wingman21 `AGENTS.md`. Re-read the latest version before changing component responsibilities or shared contracts.

Re-verified on 2026-12-17 before M1A design, and again before M1B: the local Artifact WApp store still ends at v7, and a request for v8 returned only the sign-in page. The Artifact WApp catalogue still lists v7 as the latest saved version: v6 is a retired HTML page, and there is no later version or pending draft. A fresh extraction of the v7 scene (49 text elements, 8 arrows) matches this summary. The hosted pages need a signed-in session, so the hosted copy could not be compared byte for byte.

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

## Structure (M1B)

| Module | Responsibility | State |
| --- | --- | --- |
| `:android-core` | Android's `core` at a pinned commit, included read-only from an ignored snapshot (see `docs/android-core-reuse.md`): identity vault, NIP-98, NStack client, sync engine, SQLite store, outbox, codecs | Pinned; its own 2,016 tests pass at the pin |
| `core/` | UI-free Kotlin/JVM: shell state and reducer, routes, keymap, preferences codec, diagnostics model, build identity. `LinuxSession` composes Android `core` into one observable `SessionState` for the desktop | Implemented, tested with Android's in-process NStack fixture |
| `integration/` | XDG paths, platform and session probe, XDG portal colour scheme, preferences file, and the freedesktop Secret Service adapter (`secret-tool`) behind Android's `VaultSecretStore` and `SessionKeyStore` | Implemented; tested with fakes, and against a real gnome-keyring in a container |
| `desktop/` | Compose Desktop window, theme, navigation strip, workspace sidebar, Home, identity and workspace screens, Chat, Artefacts, Agents, Settings and Diagnostics | Implemented, tested offscreen |
| `core/…/workspace`, `core/…/palette`, `core/…/Panes.kt` (M2) | `WorkspaceLayout` (tabs and each channel tab's panel thread, IDs only, validated and bounded), `PanePlan` (sidebar and panel widths and modes from the window width), `CommandPalette` (entries from local state, filtering). `LinuxSession` owns tabs and the panel: one observer for the conversation in front and one for the panel; the layout is saved inside the workspace's own partition | Implemented, tested on a plain JVM and with the NStack fixture |
| `core/…/artefacts`, `core/…/agents` (M1C) | Artefact list and verified HTML read over Android `core` (`artefactHTMLPayload`, SHA-256 re-check), viewer policy (CSP, guard, window spec) and window lifecycle; stored Autopilot connections (typed `app-registration` and `autopilot-connections` records, identity-checked) and the read-only Autopilot control-plane client | Implemented, tested with the NStack fixture and fakes |
| `integration/…/artefacts` and `integration/artefact-host/` (M1C) | `WebKitArtefactHost` starts the viewer process (`python3 -I artefact-host.py`, WebKitGTK 6.0) with a sanitised environment and JSON lines over its pipes; `PortalUriOpener` opens confirmed HTTPS links through the XDG OpenURI portal | Implemented; viewer checked live in an Ubuntu 24.04 container on Xvfb and headless sway |
| `packaging/linux/` | `install.sh` and `update.sh` that build on the target, launcher, desktop entry, icons | Implemented, smoke-tested in isolation |

Dependency direction: `desktop` -> `core` and `integration`; `integration` -> `core`; `core` -> `:android-core`.

State flows one way. `AppController` holds a `StateFlow<ShellState>` for the shell and exposes `LinuxSession.state` for account, workspace and chat state. Composables observe both and send commands; neither waits on the network.

- **Local first:** screens read Android `core`'s SQLite store through `liveQuery`. Opening a channel shows what is stored at once and starts a targeted catch-up for that channel only. One `SyncEngine` with bounded concurrency owns all network traffic; each workspace has its own store, outbox, cursor and live stream, scoped by server, account, namespace and workspace.
- **Writes:** a send turns the draft into an outbox item in one SQLite transaction, and the outbox signs it when it sends. A signed send that failed is never turned back into a draft (it may have reached the server); it can be retried or removed.
- **Identity:** Android's PIN-sealed vault. The per-install vault secret and the trusted session key are Secret Service items; no secret is written to disk. Without a Secret Service, nothing is created and nothing unlocks. The app never exports the key.
- **Lock gate:** while the identity is not unlocked the session is sealed and its state holds only the identity and keyring status, so the window shows a full-screen unlock screen, as the Mac `RootView` does. Lock seals at once on the calling thread, without waiting for the command lane, cancels the running command and discards any result that arrives later; pausing the workspaces and revoking the session key follow in the background, and quitting waits for that revocation. Unlock returns to the workspace and conversation (or startup offer) that were in front, with live updates and the draft typed before Lock.
- **Drafts:** composer text is saved to the conversation it was typed in after a short pause, and at once on a conversation or workspace switch, send, Lock or quit.
- **Artefact viewer (M1C):** the app UI is Compose only. The HTML content of an artefact, and nothing else, is rendered by a separate helper process: a GTK 4 window with a WebKitGTK 6.0 view, an ephemeral network session and WebKit's bubblewrap sandbox for the web process. Three independent layers stop the page reaching anything: the same CSP as the Mac, Android and web clients; a WebKit content filter that blocks every non-`data:`/`blob:`/`about:` load; and the helper's navigation, popup, permission and download refusals. There is no script bridge, storage or cookies. The helper refuses to start without bubblewrap, with an unsafe environment (`LD_*`, `WEBKIT_*`, `PYTHON*`, GTK module paths), with a document that does not begin with the CSP, or when the content filter or a required setting fails. It first loads a blank page and inspects the web process it started: without its own mount, network and PID namespaces, a seccomp filter and no descriptor to the app's pipes, it shows nothing; it checks again once the artefact has loaded. The app sends the verified HTML once over stdin; the helper moves that pipe and its event pipe to private close-on-exec descriptors before WebKit starts, so WebKit's processes inherit only `/dev/null`, and reports events (loaded, refused navigation, closed) over the private stdout pipe. The controller keys every window to the boundary (unlocked account and open workspace): Lock, another account or another workspace closes all of them, as does quitting. If the app dies the pipes close and the helper exits; it also checks its parent every second. A link the person clicks is offered and opens in the browser through the XDG OpenURI portal (HTTPS only) after confirmation.
- **Autopilot status (M1C):** read only. The target is a typed address, else the workspace's stored Autopilot connection, else the descriptor's advertised service. `GET …/control-plane/v1/health` and `…/agents` are signed with NIP-98 by the unlocked account (never a bot) for the workspace owner, as on the Mac; redirects are refused. No agent commands are sent.
- **Startup:** the session restores the identity, reopens the enabled workspaces from local state and offers to resume the last conversation, as the Mac does.

## Reference clients

- **Mac (`native-ip`)**: full functional reference.
- **Android (`android/core`)**: plain Kotlin/JVM 21 module (no `android.*` imports; pinned at `8f36ed8d`) using kotlinx serialization and coroutines, OkHttp, BouncyCastle, secp256k1 and bundled `androidx.sqlite`. Consumed read-only as a pinned dependency, never copied (see `docs/android-core-reuse.md`).

## Open decisions

1. **Android `core` pin mechanism:** M1B uses a `git archive` snapshot of a published commit, taken by `scripts/android-core-snapshot.sh`. A published artefact remains possible later and needs the Android owners' agreement (see `docs/android-core-reuse.md`).
2. Linux FIPS/direct transport scope.
3. **Runtime strategy:** M1A bundles a Java 21 runtime that `jlink` builds on the target (`:desktop:linuxAppImage`). Distro packages (Arch for Omarchy, then `.deb`) may choose differently.
4. **Authorised test targets:** none is in the inventory yet. Omarchy and Ubuntu desktop verification is blocked until one is.
5. **Native Wayland:** the app runs through XWayland. Native Wayland is M1C work.
6. The whiteboard still says "Tower"; current naming is NStack.
7. **Out-of-process HTML viewer (decided 2026-12-17, approved by the project manager as a narrow clarification of the repository rule):** Compose is the only toolkit for product UI. The single exception is a separate, sandboxed GTK 4 + WebKitGTK 6.0 process that renders the saved HTML content of an artefact in its own window; it is never embedded in the app window and carries no Ambulando screens, navigation, controls or confirmations. The rule is recorded in `desktop/AGENTS.md`. Conditions, each enforced in code and checked by the live tests: the shared artefact CSP, the no-network content filter and the navigation, popup, permission and download refusals; an ephemeral session and no script bridge; the web process verified at run time (on a blank page, before content, and again after loading) to have its own mount, network and PID namespaces, a seccomp filter and no descriptor to the app's pipes, or nothing is shown; a minimal child environment with no credentials or signer; HTTPS links only after a Compose confirmation, opened by the system browser; and every viewer closed on Lock, account or workspace change, quit and app crash. Widening it (other content, product UI, a bridge) needs a new decision.
8. **Autopilot control-plane read in Android `core`:** Linux carries its own small read-only client (`core/…/agents/AutopilotControlPlane.kt`, ported from the Mac). If Android adds the same read, Linux should consume it from the pin instead; that is a proposal for the Android owners.
