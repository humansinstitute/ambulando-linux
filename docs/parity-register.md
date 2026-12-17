# Mac parity register

This register lists what the Mac app does and where each capability stands on Linux. It is the M0 inventory and the checklist for later milestones. Status has evidence behind it or says "not started".

- **Reference:** `~/code/ambulando/native-ip` (repository `humansinstitute/ambulando-swift`) at commit `1e00d8d`, read on 2026-12-17. Read `docs/mac.md`, `docs/parity-matrix.md`, `docs/navigation-strip.md`, `docs/mac-startup-recovery.md`, `Ambulando/App/AppModel+Sections.swift`, `AmbulandoMac/AmbulandoCommands.swift`, `AmbulandoMac/MacWorkspaceShell.swift` and `Ambulando/Theme/AmbulandoTheme.swift`.
- **Rule:** match the Mac's behaviour and information architecture without copying Swift code. Record deliberate differences here.
- **Status values:** *Shell only* (the Linux screen exists and states that data is not available), *Done (local tests)*, *Done (target)* (verified on a real Omarchy or Ubuntu machine), *Not started*.

## Shell, navigation and appearance (M1A)

| Mac capability | Linux surface | Milestone | Status |
| --- | --- | --- | --- |
| Sections Deck, Chat, Tasks, Artefacts, Files, Agents, Context, in that order (`AppMode`) | Navigation strip with the same titles and order | M1A | Done (local tests) |
| Agents and Context hidden by default; Chat can be hidden (Settings) | Settings › Sections, the same defaults | M1A | Done (local tests) |
| Apps in the sidebar, not the strip (Mac source build 202) | Sidebar item "Apps" | M1A | Shell only |
| Strip begins with the sidebar toggle, then Home (Mac source build 118) | Same order | M1A | Done (local tests) |
| Go menu: ⌘1…⌘n opens the numbered visible section | Ctrl+1…Ctrl+9 | M1A | Done (local tests) |
| ⌘[ Back | Ctrl+[ and Alt+Left; bounded history that skips hidden sections | M1A | Done (local tests) |
| ⇧⌘H Home | Ctrl+Shift+H | M1A | Done (local tests) |
| ⌃⌘S show/hide sidebar | Ctrl+Shift+S; compact windows show the sidebar as an overlay closed with Escape | M1A | Done (local tests) |
| ⌘+ / ⌘− / ⌘0 text size | Ctrl+= (or +), Ctrl+−, Ctrl+0; 85 % to 150 % | M1A | Done (local tests) |
| ⌘, Settings (separate window on Mac) | Ctrl+, opens Settings in the main window | M1A | Done (local tests). *Deliberate difference:* one window suits tiling compositors. |
| Appearance System / Light / Dark | Settings › Appearance; System reads the XDG portal colour scheme | M1A | Done (local tests); portal reading not yet checked on a target |
| `Amb` colour tokens, light and dark | `Theme.kt` uses the same values | M1A | Done (local tests) |
| Section icons beside titles (SF Symbols) | Text-only strip | Later | Not started. *Gap:* needs a Linux icon set. |
| Search (⌘F) | Ctrl+K palette searches tabs, channels and commands by name only | M2 | Partial. *Gap:* no message, task, document or file search |
| Settings › diagnostics with a Workspace state block (Mac source build 118) | Diagnostics screen (Ctrl+Shift+D): build, platform, session, XDG paths, integration states, keyring, identity state and NStack connection counts, copyable report with the home folder shown as `~` | M1A, M1B | Done (local tests) |
| Keyboard reachability and labels | Tab order, visible focus ring, F6 cycles strip/sidebar/content, labelled controls | M1A | Done (local tests) |
| Unified Deck header, breadcrumb and greeting (Mac source build 282) | Home shows the open workspace, server and sync state, or "No workspace open" | M2 | Shell only |

## Identity, connection and sync (M1B)

Status as of build 3. "Done (local tests)" means tested against an in-process NStack fixture on macOS and in an Ubuntu 24.04 container. Build 3 also ran chat, Lock, offline retry and restart against a disposable local NStack (Tower source) with two synthetic accounts, and checked the full-screen lock and a dismissed keyring unlock prompt in an Ubuntu 24.04 sway VM. Nothing has run on a production NStack channel or on Omarchy.

| Mac capability | Linux surface | Milestone | Status |
| --- | --- | --- | --- |
| Identity import (nsec) into a PIN-sealed vault | Import screen: nsec, PIN and confirmation. Android `core`'s vault; the vault secret is an item in the freedesktop Secret Service | M1B | Done (local tests); real gnome-keyring checked in a container and an Ubuntu sway VM |
| Stays unlocked across restarts until Lock; ⇧⌘L Lock | Trusted session key held in the Secret Service; Ctrl+Shift+L and Settings › Account › Lock. Lock is immediate even while a request is stalled; the window shows only a full-screen unlock screen (Mac `RootView`), with no workspace, channel or message behind it. Unlock returns to the open conversation, live, with its draft. The next start asks for the PIN | M1B | Done (local tests, local NStack, Ubuntu sway VM) |
| Fails closed without protected storage | No Secret Service: import refused with install advice, nothing written; a stored vault secret that disappears leaves the identity unavailable rather than replaced; a locked keyring whose unlock prompt is dismissed leaves the identity locked and its items unchanged | M1B | Done (local tests, container, Ubuntu sway VM with gnome-keyring 46.1) |
| Create a new identity; import an encrypted key (ncryptsec) | None | Later | Not started |
| NIP-98 request signing, nStack service descriptor | Android `core`'s signer and descriptor check; Flight Deck PG (`flightdeck.pg`) servers. Servers offering only `workspaces.core.v1` are refused, as on Android | M1B | Done (local tests) |
| Add a workspace by server address; "no workspaces yet" with account ID to share | Add a workspace screen: address, Check again, Copy account ID | M1B | Done (local tests) |
| Connection codes, QR and FIPS connection | None | Later | Not started |
| Workspace discovery, selection and multi-workspace storage | Workspace list after sign-in; one isolated store, outbox and stream per server, account, namespace and workspace | M1B | Done (local tests) |
| Scopes and channels in the sidebar | Sidebar lists the open workspace's scopes and channels | M1B | Done (local tests) |
| Chat history, threads and replies | Chat screen: channel feed, open a thread, reply, back to the channel | M1B | Done (local tests) |
| Send with durable outbox, drafts kept per conversation | Enter sends, Shift+Enter adds a line; drafts saved as you type and at once on a switch, send, Lock or quit. Unsent messages read "Waiting to send", "Sending…", "Not sent yet; retrying" or "Not sent"; failed sends stay visible with Retry, Edit (before signing) and Remove | M1B | Done (local tests, local NStack) |
| Live updates (SSE) with cursor recovery; write gate and access fencing | Android `core`'s live stream and write gate | M1B | Done (local tests; local NStack for a human workspace owner). Open: an *agent* member created by Tower's setup script receives no live updates on build 2 or 3 (new messages appear when the conversation is reopened) |
| Startup restores the workspace and offers to resume the last conversation | Home shows the workspace and a Resume button; drafts and unsent messages persist | M1B | Done (local tests) |
| ⌘R Refresh Data | Ctrl+R | M1B | Done (local tests) |
| Mentions, reactions, edit, delete, image paste and attachments | None | M2 or later | Not started |
| Profiles and avatars | Short account IDs | Later | Not started |
| Unread state and notifications | None | Later | Not started |

## Browser, Autopilot and local agents (M1C)

Status as of build 4 (local integration). "Done (local tests)" here means tested with Android's in-process NStack fixture and fakes on macOS and Linux, and the viewer checked live in a disposable Ubuntu 24.04 container (Xvfb and headless sway). Nothing has run on Omarchy, on a real Ubuntu desktop, on a live NStack or against a live Autopilot.

| Mac capability | Milestone | Status |
| --- | --- | --- |
| Open an HTML artefact in its own window (Mac independent artefact window, `WKWebView` with the shared CSP) | M1C | Done (local tests, container). Artefacts lists HTML artefacts of the open channel or workspace from local state, refreshes that channel's scope at user priority, and opens the exact saved revision (digest re-checked) in a separate sandboxed WebKitGTK 6.0 viewer window. *Deliberate difference:* the viewer is a separate process and window, not a pane of the app, so the app UI stays Compose |
| Artefact viewer isolation (no network, storage, bridge, popups or navigation; external links only after confirmation) | M1C | Done (container): zero sentinel requests from the viewer on X11 and Wayland, the unprotected control reaches the sentinel, the web process runs in separate namespaces with seccomp. Confirmed HTTPS links open through the XDG OpenURI portal (portal not yet checked on a desktop) |
| Viewer windows close on Lock, account or workspace change, quit and app crash | M1C | Done (local tests, container: app close, Lock with the real session, and SIGKILL of the app process leave no viewer or web process) |
| Whiteboards, System Flows, editing and comments on artefacts | M2 | Not started; Artefacts counts them but does not open them |
| In-app browser tabs with NIP-07 signing (⌘T, ⇧⌘B) | Later | Not started |
| WApps and napplets (Apps) | Later | Not started |
| Agents section: Autopilot health and agents (Mac `AgentsView`, control-plane reads) | M1C | Done (local tests): stored connections from typed NStack records with the Mac's identity checks, target precedence address › stored › advertised, reads signed by the unlocked account for the workspace owner. Read only |
| nStack agent setup over HTTPS; instructing agents | Later | Not started (no agent commands are sent) |
| Local agent host (Pi Durable runtime, internet-off boundaries) | M1C or later | Not started; needs a Linux sandboxing design |
| Native Wayland window | M1C | Not started. The app currently runs through XWayland on Hyprland; the artefact viewer runs natively on Wayland. |

## Desktop workspace (M2, build 5)

Status as of build 5 (local, provisional). "Done (local tests)" means offscreen Compose and session tests against Android's in-process NStack fixture, on macOS and in a disposable Ubuntu 24.04 container, at 1500, 1400, 1200, 960 and 480 px windows. Nothing has run on Omarchy or a real Ubuntu desktop. Native-ip reference compared at `fffc60b`. Details: `docs/desktop-workspace.md`.

| Mac capability | Linux surface | Milestone | Status |
| --- | --- | --- | --- |
| Thread popout over Chat (Mac `ThreadView` popout, build 11 presenter) | Thread panel beside the channel, with its own messages, live updates, unsent replies and draft; over the conversation in narrow windows (**Back to #channel**, Escape); collapse (Ctrl+Backslash), close, open in a tab | M2 | Done (local tests). *Deliberate difference:* beside the channel when there is room, for tiled windows |
| Retained tabs (Mac thread artefact tabs, browser tabs) | Conversation tabs per workspace: channel or thread, unique, at most 12, Ctrl+T new tab, Ctrl+W close, Ctrl+Tab/Ctrl+Page Up/Down, Alt+1–9, Ctrl+Shift+Page Up/Down to move; only the tab in front is observed | M2 | Done (local tests). *Deliberate difference:* the Mac has no conversation tabs; Ctrl+T is the new-tab palette while Linux has no in-app browser |
| Resizable sidebar (`MacSidebarSizing` 168–380, remembered) and resizable split | Sidebar and thread panel dividers: pointer drag or keyboard (focus, Left/Right, Shift for larger steps); widths and collapse saved and clamped | M2 | Done (local tests) |
| Menu-bar commands reachable by keyboard (`AmbulandoCommands`) | Command palette (Ctrl+K): tabs, channels, direct messages, other enabled workspaces and shell commands with shortcuts; only actions that work in the current state; nothing from a workspace while locked | M2 | Done (local tests). *Linux addition:* the Mac uses its menu bar |
| Window restoration | Per-account, per-workspace tabs and panel thread restored from the workspace's own partition (IDs only, validated, bounded); pane widths from preferences. Window size and position are left to the compositor | M2 | Done (local tests) for tabs and panes. *Gap:* window geometry not saved |
| Tiling-friendly layout | Pane plan by window width: inline sidebar and panel beside the conversation at half a 1920 px screen; panel over the conversation when the conversation would fall under 360 dp; compact overlay sidebar | M2 | Done (local tests at 480, 960, 1200, 1400 and 1500 px) |
| Separate document, canvas, browser and chat windows | None | Later | Not started. *Gap:* multi-window needs one session owner shared by several windows; not designed |

## Workflows after M1 (M2 and later)

| Mac capability | Status |
| --- | --- |
| Deck: Daily Briefing, Latest updates (All/Unread/Mine, filters, search), Goals, Pinned, In progress, Canvases | Not started |
| Tasks list and board, detail, state, comments, Reminders | Not started |
| Artefacts: rich document reader and editor, comments, versions and export; thread artefact tabs | Not started (HTML artefacts open read-only since M1C) |
| Files: folders, preview, upload and download, transfers | Not started |
| Context outline | Not started |
| Canvases and Excalidraw boards in their own windows | Not started |
| Search (⌘F), notifications (⇧⌘N), personal inbox, chief of staff, routines | Not started |
| Window restoration, tiling-friendly panels and tabs (task milestone M2) | Done (local tests) in build 5; see "Desktop workspace (M2)" above. Window geometry and multi-window are gaps |
| FIPS direct transport | Not started; scope is an open decision in `docs/architecture.md` |

## Mac features with no Linux counterpart planned

- macOS login items, App Sandbox containers, Keychain access groups and the separately signed agent helper bundle. Linux uses XDG directories, the Secret Service and its own process model.
- iPhone and iPad layouts.
