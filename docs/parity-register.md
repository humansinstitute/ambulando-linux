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
| Settings › diagnostics with a Workspace state block (Mac source build 118) | Diagnostics screen (Ctrl+Shift+D): build, platform, session, XDG paths, integration states, copyable report with the home folder shown as `~` | M1A | Done (local tests); Workspace state block arrives with M1B sync |
| Keyboard reachability and labels | Tab order, visible focus ring, F6 cycles strip/sidebar/content, labelled controls | M1A | Done (local tests) |
| Unified Deck header, breadcrumb and greeting (Mac source build 282) | Home screen states "No workspace connected" | M2 | Shell only |

## Identity, connection and sync (M1B)

| Mac capability | Milestone | Status |
| --- | --- | --- |
| Identity import (nsec), PIN-sealed vault, lock/unlock (⇧⌘L) | M1B | Not started. Linux stores secrets in the freedesktop Secret Service and fails closed when it is missing. |
| NIP-98 request signing, nStack service descriptor | M1B | Not started; planned from Android `core` at a pinned commit |
| Workspace discovery, selection and multi-workspace storage | M1B | Not started |
| Chat history, threads, send with durable outbox, drafts | M1B | Not started |
| Live updates (SSE) with cursor recovery; write gate and access fencing | M1B | Not started |
| Mentions, reactions, edit, delete, image paste and attachments | M1B and later | Not started |
| Profiles and avatars | M1B | Not started |
| ⌘R Refresh Data | M1B | Not started; not bound on Linux until there is data to refresh |

## Browser, Autopilot and local agents (M1C)

| Mac capability | Milestone | Status |
| --- | --- | --- |
| In-app browser tabs with NIP-07 signing (⌘T, ⇧⌘B) | M1C | Not started |
| WApps and napplets (Apps) | M1C | Not started |
| Agents section; nStack agent setup over HTTPS | M1C | Not started |
| Local agent host (Pi Durable runtime, internet-off boundaries) | M1C or later | Not started; needs a Linux sandboxing design |
| Native Wayland window | M1C | Not started. The app currently runs through XWayland on Hyprland. |

## Workflows after M1 (M2 and later)

| Mac capability | Status |
| --- | --- |
| Deck: Daily Briefing, Latest updates (All/Unread/Mine, filters, search), Goals, Pinned, In progress, Canvases | Not started |
| Tasks list and board, detail, state, comments, Reminders | Not started |
| Artefacts: rich document reader and editor, comments, versions and export; thread artefact tabs | Not started |
| Files: folders, preview, upload and download, transfers | Not started |
| Context outline | Not started |
| Canvases and Excalidraw boards in their own windows | Not started |
| Search (⌘F), notifications (⇧⌘N), personal inbox, chief of staff, routines | Not started |
| Window restoration, tiling-friendly panels and tabs (task milestone M2) | Not started |
| FIPS direct transport | Not started; scope is an open decision in `docs/architecture.md` |

## Mac features with no Linux counterpart planned

- macOS login items, App Sandbox containers, Keychain access groups and the separately signed agent helper bundle. Linux uses XDG directories, the Secret Service and its own process model.
- iPhone and iPad layouts.
