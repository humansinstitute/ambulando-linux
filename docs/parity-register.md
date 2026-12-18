# Mac parity register

This register lists what the Mac app does and where each capability stands on Linux. It is the M0 inventory and the checklist for later milestones. Status has evidence behind it or says "not started".

- **Reference:** `~/code/ambulando/native-ip` (repository `humansinstitute/ambulando-swift`) at commit `1e00d8d`, read on 2026-12-17. Read `docs/mac.md`, `docs/parity-matrix.md`, `docs/navigation-strip.md`, `docs/mac-startup-recovery.md`, `Ambulando/App/AppModel+Sections.swift`, `AmbulandoMac/AmbulandoCommands.swift`, `AmbulandoMac/MacWorkspaceShell.swift` and `Ambulando/Theme/AmbulandoTheme.swift`.
- **Rule:** match the Mac's behaviour and information architecture without copying Swift code. Record deliberate differences here.
- **Status values:** *Shell only* (the Linux screen exists and states that data is not available), *Done (local tests)*, *Done (target)* (verified on a real Omarchy or Ubuntu machine), *Not started*.

## Shell, navigation and appearance (M1A)

| Mac capability | Linux surface | Milestone | Status |
| --- | --- | --- | --- |
| Sections Deck, Chat, Tasks, Artefacts, Files, Agents, Context, in that order (`AppMode`) | Underlined section tabs under the location bar: Deck, Chat, Tasks, Artefacts, Files, Context. Since build 6 Agents, like Apps, is a sidebar destination (Mac `MacSidebar`) | M1A, build 6 | Done (local tests) |
| Context hidden by default; Chat can be hidden (Settings) | Settings › Navigation, the same defaults. Agents is always reachable from the sidebar | M1A, build 6 | Done (local tests) |
| Apps in the sidebar, not the strip (Mac source build 202) | Sidebar item "Apps" with its icon | M1A | Shell only |
| Strip begins with the sidebar toggle, then Home (Mac source build 118) | Same order | M1A | Done (local tests) |
| Go menu: ⌘1…⌘n opens the numbered visible section | Ctrl+1…Ctrl+9 | M1A | Done (local tests) |
| ⌘[ Back | Ctrl+[ and Alt+Left; bounded history that skips hidden sections | M1A | Done (local tests) |
| ⇧⌘H Home | Ctrl+Shift+H | M1A | Done (local tests) |
| ⌃⌘S show/hide sidebar | Ctrl+Shift+S; compact windows show the sidebar as an overlay closed with Escape | M1A | Done (local tests) |
| ⌘+ / ⌘− / ⌘0 text size | Ctrl+= (or +), Ctrl+−, Ctrl+0; 85 % to 150 % | M1A | Done (local tests) |
| ⌘, Settings (separate window on Mac) | Ctrl+, opens Settings in the main window | M1A | Done (local tests). *Deliberate difference:* one window suits tiling compositors. |
| Appearance System / Light / Dark | Settings › Appearance; System reads the XDG portal colour scheme | M1A | Done (local tests); portal reading not yet checked on a target |
| `Amb` colour tokens, light and dark | `Theme.kt` uses the same values | M1A | Done (local tests) |
| Section and control icons (SF Symbols) | Material Symbols (outlined), the set Android uses, from `material-icons-extended` | Build 6 | Done (local tests) |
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
| Thread popout over Chat (Mac `ThreadView` popout, build 11 presenter) | Build 5–6: a thread panel beside the channel. Since build 7: the Mac thread modal over the window (see "Mac visual parity (build 7)"), with its own messages, live updates, unsent replies and draft; hide (Ctrl+Backslash), close (Escape), expand, open in a tab | M2, build 7 | Done (local tests) |
| Retained tabs (Mac thread artefact tabs, browser tabs) | Conversation tabs per workspace: channel or thread, unique, at most 12, Ctrl+T new tab, Ctrl+W close, Ctrl+Tab/Ctrl+Page Up/Down, Alt+1–9, Ctrl+Shift+Page Up/Down to move; only the tab in front is observed | M2 | Done (local tests). *Deliberate difference:* the Mac has no conversation tabs; Ctrl+T is the new-tab palette while Linux has no in-app browser |
| Resizable sidebar (`MacSidebarSizing` 168–380, remembered) and resizable split | Sidebar and thread panel dividers: pointer drag or keyboard (focus, Left/Right, Shift for larger steps); widths and collapse saved and clamped | M2 | Done (local tests) |
| Menu-bar commands reachable by keyboard (`AmbulandoCommands`) | Command palette (Ctrl+K): tabs, channels, direct messages, other enabled workspaces and shell commands with shortcuts; only actions that work in the current state; nothing from a workspace while locked | M2 | Done (local tests). *Linux addition:* the Mac uses its menu bar |
| Window restoration | Per-account, per-workspace tabs and panel thread restored from the workspace's own partition (IDs only, validated, bounded); pane widths from preferences. Window size and position are left to the compositor | M2 | Done (local tests) for tabs and panes. *Gap:* window geometry not saved |
| Tiling-friendly layout | Pane plan by window width: inline sidebar at half a 1920 px screen, compact overlay sidebar in a quarter tile. Since build 7 the thread is a modal sized from the window (full window under 600 dp) | M2, build 7 | Done (local tests at 480, 900, 960, 1200, 1280 and 1400 px) |
| Separate document, canvas, browser and chat windows | None | Later | Not started. *Gap:* multi-window needs one session owner shared by several windows; not designed |

## Mac visual parity (build 6)

Build 6 makes Linux look like the current Mac app, reading `native-ip` at `c70598d`. Its sources are `AmbulandoTheme.swift`, `RootView`, `LockScreen`, `ImportIdentityView`, `ConnectView`, `MacWorkspaceShell`, `MacSidebar`, the composer, the message rows and the Mac settings window. Android `core` supplies the shared fonts and icons. Status: tested locally through offscreen Compose captures of every state below, at 1440 × 900 (light and dark) and 900 × 820, using the in-process sample NStack and a throwaway identity.

| Mac surface | Linux build 6 | Status |
| --- | --- | --- |
| Type: Geist and Geist Mono at the Mac sizes (26/22/17/15/13/12/11/10) | Same OFL fonts, bundled; the same scale in `AmbType` | Done (local tests) |
| Signed out and connect (`ImportIdentityView`, `ConnectView`): a centred 620 pt column with no workspace shell | Onboarding column, 620 dp, with the passage mark and motto, a panel form and a Settings, Diagnostics and build footer. No sidebar or tabs before a workspace opens | Done (local tests) |
| Lock (`LockScreen`): mark, title, short npub, centred PIN | Same layout; Enter unlocks; wrong PIN shown in an error notice | Done (local tests) |
| Shell: full-height card sidebar and a two-line header (location bar 38 pt with sidebar toggle, workspace avatar as Home, breadcrumb, refresh; then underlined section tabs) | Same structure and metrics | Done (local tests) |
| Sidebar: Home, Apps, Agents rows (24 pt icon, 36 pt rows), Unread & Active, Scopes accordion (closed at start), DMs, workspace footer card with a switcher | Same order and states. Settings, Diagnostics, Lock and the build number are in the workspace footer menu | Done (local tests) |
| Chat: monogram avatars, day separators, own messages in an accent bubble, composer in a rounded muted field with a round send button | Same | Done (local tests) |
| Settings window: category list (Personal, Workspace, System) with theme cards and text size | Two-pane Settings in the main window with Appearance, Navigation, Identity, Keyboard and About | Done (local tests) |

Deliberate differences and gaps in build 6 (build 7 below replaces the Home, sidebar, Settings and composer items):

- Settings opens in the main window rather than its own window, to suit tiling compositors.
- Home shows workspace status, the conversation to resume and unread channels. It is not the Mac Deck.
- The Mac's Inbox, Goals, Reminders, Routines, Solo and DM conversation rows have no Linux counterpart yet, so the sidebar omits them rather than showing dead rows.
- The composer has no attachment, voice or mention controls.
- Creating a new identity and importing an `ncryptsec` backup are not available.
- Nothing in build 6 has yet run on Omarchy. Ubuntu results are in the build 6 verification record.

## Mac visual parity (build 7)

Build 7 resolves the P0 and P1 differences of the independent build 6 review against the Mac at `native-ip` `c70598d` (the review checked that the Mac matrix still holds at 338). Its sources are `MacUnifiedDeckView`, `ConversationInbox` (`ChannelNavigatorView.swift`), `ThreadFocus` and `ModalCard`, `DeckThreadComposer`, `MacSidebar`, `MessageRow`, `ChatTime` and `SettingsView`. Status: tested locally through offscreen Compose tests and captures at the Mac main window size 1280 × 820 and a 900 × 820 half tile, light and dark, using the in-process sample NStack and a throwaway identity. Everything shown comes from the local store. Linux shows plain "not in this Linux build" text where it has no data; it never shows sample content. Mac controls whose action Linux cannot perform yet stay in their Mac place but are disabled: dimmed, not a Tab stop, announced as a disabled button whose name gives the reason, with the reason as a hover tooltip (one wording source, `NotOnLinux` in `MacControls.kt`). The parity walk checks the controls are disabled and carry the reason, that every build caption equals the generated build metadata (`ambulando.build`), and that the sidebar still opens the read-only Agents section.

| Mac surface | Linux build 7 | Status |
| --- | --- | --- |
| Home is the workspace Deck: greeting with first name and date, the private Daily briefing card, Latest updates (filter chip, All/Unread/Mine, search, +, rows by day with the five-day window, "Quiet over the last 5 days" with Show all activity and Start a new thread), and Goals, Pinned and In progress beside it from 860 pt | Same layout, metrics and empty states. Latest updates lists the workspace's conversations from the local store (Android `core` `conversations()`), windowed with `DeckActivity.withinWindow`. The Deck tab is underlined on Home | Done (local tests). The briefing card has the Mac day controls and refresh (disabled) and a working collapse. *Gap:* briefing, goals, pins and tasks are not read on Linux; their cards say so. The filter chip is labelled "Chats" (the Mac says "Everything") because the Linux Deck lists only conversations. The filter chip offers the window (last five days or all activity) and says that tasks, docs and files are not in the Linux Deck yet |
| Chat root is the conversation inbox: Search chats, All/Unread/Mine, "+ New thread", cards with unread dot, Unread capsule, date, channel, up to four avatars, reply count and excerpt | Same, over Android `core` `conversations()` and its full-text search with hit highlighting. Titles and excerpts show the first line with "…" when more follows, as the Mac's one-line text does, so multi-line markdown never spills into a card. Search on the left; the filter and New thread at the right edge. Choosing the Chat tab again returns to the inbox | Done (local tests) |
| Thread modal (`ModalCard`): 22 % backdrop, card min(window − 96, 1120) × (window − 40), 14 pt corners; header glyph, title, refresh, `…`, expand, close; channel row with avatars; hairline-separated messages; Reply composer | Same metrics; full window under 600 dp. `…` offers Open in a tab. Escape, the close button or a backdrop click closes it, and the draft stays with the thread. Keyboard focus stays in the card while it is open | Done (local tests). Pin and thread artefacts are in the header, disabled with the reason. *Gap:* pin, add-to-goal, the artefacts panel and reactions are not on Linux |
| New thread (`DeckThreadComposer` in the modal) | Same: "New thread", choose a channel (preselected from the channel in front, or the only channel), then write. Sending posts to the channel through the outbox and shows the channel | Done (local tests) |
| Message rows: delivered dot, `…` menu, `ChatTime` labels ("4:39 pm" today, otherwise "23 Oct at 4:39 pm") | Same. `…` offers Copy text. The Mac reaction row (thumbs up, add reaction) is under each message, disabled with the reason | Done (local tests). *Gap:* reactions are not synced or sent on Linux |
| Composer: tool glyphs, a muted 18 pt field with no border, a 30 pt send arrow that is grey when empty | Field and send arrow as the Mac. The five tool glyphs (Routines, Photos, Voice, Files, Mention) are in the Mac order, disabled with the reason, in the channel, thread and New thread composers | Done (local tests). *Gap:* none of the tools works on Linux yet |
| Sidebar: Home, Inbox, Goals, Routines, Apps, Agents; Solo (Chief of Staff, Note to self, Topics); Unread & Active; Scopes; Manage scopes; DMs and Directory; workspace footer | Same order and typography; scope names are footnote, heavy and muted as on the Mac. Inbox, Goals, Routines and the Solo pages open a page saying they are not in this Linux build. Agents is the real read-only Autopilot status screen; Apps says it is not in this Linux build. Manage scopes lists the workspace's scopes read-only. The open channel is marked once: in its expanded scope, otherwise under Unread & Active | Done (local tests). Each scope has the Mac `+`, disabled because Linux cannot create channels yet (the Mac shows it only where the member may create channels) |
| Settings window (980 × 690) with Search settings and the Personal, Workspace and System groups; accent selected row; body-size labels | A modal Settings window of the same size over the app, with Search settings, Appearance, Navigation, Identity, Keyboard (Linux), Manage Workspace (the workspaces on this computer), Connection (servers, Add a workspace), Advanced (Diagnostics) and About. The index names the Mac pages Linux lacks | Done (local tests). *Gap:* Profile, Notifications, Documents, Usage & Billing, Attention and Agents settings |
| No page title band under the tabs; breadcrumb shows location only; focus rings only after keyboard use; `deckPage` background | Same. The channel view has no "# channel" band; its heading is announced for keyboard and screen-reader users and only drawn while focused | Done (local tests) |
| Default main window 1280 × 820 | Same first size; the compositor may tile it | Done (local tests) |

Remaining differences after build 7:

- Linux reads no briefings, goals, pins, tasks, routines, reminders, personal Inbox, Chief of Staff, notes or topics. Their pages and cards say so.
- Reactions, composer tools, attachments, voice and the mention picker are shown but disabled.
- Tasks, Files and Context remain "Not available on Linux yet" pages (the Mac shows tables). Artefacts is the Linux list with the sandboxed viewer, not the Mac table. (Tasks, Artefacts and Files are Mac tables since build 8.)
- Connect has no connection code, QR or "Found for your account".
- Conversation tabs remain a Linux addition; the strip appears once a second conversation is open.
- The per-scope `+` is disabled; there is no channel management.
- Settings is a modal over the app (the Mac uses a separate window). The page behind stays as it was.
- The Deck greeting uses the member's own label, as the Mac does; the shared sample data names the viewer "You", so fixture renders read "Good afternoon, You".

## Mac surfaces (build 8)

Build 8 replaces the remaining placeholder pages with the Mac layouts, read against `native-ip` `ddae0d4` and the reference captures from `695be18`. Sources: `AmbTable` and `ChannelBarLayout` (table metrics, column fitting and toolbar wrapping), `TasksView`, `DocsViews`, `FilesView`, `PersonalInboxView`, `GoalsOverview`, `MacRoutines`, `ToolboxView`, `AgentsView.macPage`, `MacAgentsColumns`, `MacUnifiedAgentList` and `UnifiedInProgressSection`. Tasks, artefacts and files are read from the local store over the Android `core` readers, and refreshed through its existing `refreshTasks`, `refreshDocs` and `refreshFiles` (NStack record routes the Mac and Android already use; no new contract). Records whose access was removed, archived records and records in channels the account cannot see are left out. Status: tested locally through offscreen Compose tests and captures at 1280 × 820, 900 × 820 and 760 × 820 in light and dark, and at 130 % and 175 % text, using the in-process sample NStack and a throwaway identity.

| Mac surface | Linux build 8 | Status |
| --- | --- | --- |
| Tasks table: search (at most 260), Sort and Group menus, List/Board, "New task"; labels row; status groups with ring, count and collapse; rows with checkbox, status, assignee, size dot, channel, updated and `•••`; columns dropped in the Mac order as space runs out | Same metrics and drop order, over the workspace's local tasks. Search, sort (Updated, Size, Title), grouping (Status, Size, Assignee, Channel, None), collapse and the read-only board work | Done (local tests). *Gap:* New task, selection, task detail, state changes and the group `+` are disabled with the reason |
| Artefacts table: search, Type, Sort and Group menus, "New artefact"; Title, Type, Channel, Updated | Same, listing documents and artefact files (HTML, whiteboard, System Flow by the shared `ArtefactType` rules). An HTML row opens the verified revision in the sandboxed viewer window when the viewer is available; the viewer notices stay above the table | Done (local tests). *Gap:* documents, whiteboards and System Flows do not open on Linux; New artefact is disabled |
| Files table: Sort and Group (Channel, Kind, None), "Upload file"; channel groups, folders that open in place, file badge, kind, size, channel, updated | Same, over local files and folders | Done (local tests). *Gap:* upload, preview and download are disabled |
| Inbox page: "Inbox", Active / Processed, refresh, "+ Capture", the tray | Same header and controls, disabled; a status strip and an empty state say the Inbox is not read on Linux | Done (local tests). *Gap:* the personal Inbox is not on Linux |
| Goals page: "Goals", "New goal", Cards / Table / Split / Tree | Same frame, controls disabled, and an empty state saying goals are not on Linux | Done (local tests). *Gap:* goals |
| Routines page: "Routines", Refresh, Overview / All Routines / Schedule / Recent Runs / Functions / Devices | Same frame, page buttons disabled, and an empty state | Done (local tests). *Gap:* routines |
| Manage apps (`ToolboxView`): Workspace apps, File apps, Built-in apps (Workspace Report, Daily Metrics), Workspace napplets, WApps and the WApps footnote | Same grouped sections; built-in apps disabled; each list says it is not listed on Linux | Done (local tests). *Gap:* apps |
| Agents: header (title, Show, Find agent, settings, +), roster column 220 (180–268) with a bordered card list and All activity, detail pane | Same layout. The roster lists the agents the verified Autopilot reports; Show and Find agent filter them (Mine is the agents that accept instructions from you; This device is empty because Linux runs no agents). Selecting an agent shows its details. The settings button and the default detail show the Autopilot connection choice and verified status | Done (local tests). *Deliberate difference:* with nothing selected the detail shows the Autopilot (the Mac shows workspace activity, which Linux does not read). *Gap:* creating agents and All activity are disabled |
| Deck: "R" monogram when no briefing is saved; In progress with count, up to five tasks and View all | Same. In progress lists the workspace's local in-progress tasks, newest first; View all opens Tasks | Done (local tests). *Gap:* goals and pins |
| Sidebar overflow | Scrolls with a thin scroll indicator when expanded scopes or larger text overflow it; text inside avatars and monograms is sized from the shape so larger text never spills out | Done (local tests) |

Remaining differences after build 8:

- The Deck filter chip still reads "Chats": Latest updates lists conversations only.
- Linux reads no briefings, goals, pins, routines, reminders, personal Inbox, Chief of Staff, notes, topics or apps.
- Tasks, artefacts and files are read-only on Linux: no creation, editing, upload, download or detail views.
- Context remains a "Not available on Linux yet" page.

## Workflows after M1 (M2 and later)

| Mac capability | Status |
| --- | --- |
| Deck: Daily Briefing, Latest updates (All/Unread/Mine, filters, search), Goals, Pinned, In progress, Canvases | Layout and Latest updates for conversations done in build 7, In progress from local tasks in build 8 (local tests). Briefing, goals, pins, canvases and task/doc/file updates not started |
| Tasks list and board, detail, state, comments, Reminders | List and board read-only since build 8 (local tests). Detail, state changes, comments and reminders not started |
| Artefacts: rich document reader and editor, comments, versions and export; thread artefact tabs | Mac table since build 8; HTML artefacts open read-only since M1C. Reader, editor, comments and versions not started |
| Files: folders, preview, upload and download, transfers | Table with folders since build 8 (local tests). Preview, upload, download and transfers not started |
| Context outline | Not started |
| Canvases and Excalidraw boards in their own windows | Not started |
| Search (⌘F), notifications (⇧⌘N), personal inbox, chief of staff, routines | Not started |
| Window restoration, tiling-friendly panels and tabs (task milestone M2) | Done (local tests) in build 5; see "Desktop workspace (M2)" above. Window geometry and multi-window are gaps |
| FIPS direct transport | Not started; scope is an open decision in `docs/architecture.md` |

## Mac features with no Linux counterpart planned

- macOS login items, App Sandbox containers, Keychain access groups and the separately signed agent helper bundle. Linux uses XDG directories, the Secret Service and its own process model.
- iPhone and iPad layouts.
