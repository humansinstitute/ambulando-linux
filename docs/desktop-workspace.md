# Desktop workspace (M2, build 5; restyled in builds 6 and 7)

Chat opens at the conversation inbox (Mac `ConversationInbox`); choosing a channel shows it, with conversation tabs once more than one conversation is open. Since build 7 a thread opens as the Mac thread modal over the window, wherever it was opened from (a reply count, an inbox card or a Deck update). The sidebar can be resized and collapsed. A command palette (Ctrl+K) reaches every tab, channel, workspace and shell command. Each account keeps the tabs of each workspace separately, and the layout follows the window's width so tiled windows stay usable. Status: source-complete and tested locally (offscreen Compose tests on macOS and in a disposable Ubuntu 24.04 container). It has not run on Omarchy or on a real Ubuntu desktop.

## What you can do

- **Inbox.** Chat's root lists every conversation of the workspace in front, newest first, from the local store: Search chats (downloaded history, with hits highlighted), All, Unread and Mine, and **New thread**. A card opens its thread as the modal; a channel post that has not started a thread opens its channel. Choosing the Chat tab while Chat is shown returns to the inbox.
- **New thread.** **New thread** (the inbox, or **+** on the Deck) opens the Mac composer modal: choose a channel (the channel in front, or the only channel, is chosen for you), then write. The message is that channel's durable draft until it is sent; sending posts it through the outbox and shows the channel.
- **Tabs.** Each tab is a channel, or a thread of a channel. Choosing a channel in the sidebar or the palette brings its tab forward if one is open; otherwise the channel replaces the conversation in the tab in front. To open a conversation in a new tab, press Ctrl+T (the palette in "new tab" mode) or choose **+** at the end of the tab strip. The strip is shown once two or more tabs are open. Up to 12 tabs; a 13th is refused with a message rather than closing one silently. Tabs show unread channels with a dot.
- **Thread modal.** "N replies" under a post, an inbox card or a Deck update opens the thread as the Mac `ModalCard`: a dimmed backdrop and a card min(window − 96, 1120) dp wide and the window height less 40 dp, or the whole window under 600 dp. The thread has its own messages, live updates, unsent replies and composer. Its draft belongs to the thread, and the channel's composer keeps the channel's draft. The header has refresh, pin and artefacts (both disabled: not on Linux yet), `…` (Open in a tab), expand (fill the window) and close. Messages show the Mac reaction row and every composer shows the Mac tool glyphs, disabled with the reason as their accessible name and tooltip. Escape, the close button or a click on the backdrop closes it. Ctrl+Backslash hides it and shows it again (**Show thread** in the channel view). Keyboard focus stays in the modal while it is open. A channel tab remembers the thread it had open.
- **Resizing.** The sidebar has a divider. Drag it, or focus it with Tab and use Left and Right (Shift for larger steps). The width and the sidebar's collapsed state are saved. The thread panel width saved by builds 5 and 6 is kept in preferences but no longer used.
- **Command palette.** Ctrl+K lists the workspace's open tabs, its channels and direct messages, the account's other enabled workspaces, and the shell's commands with their shortcuts. Type to filter (in-order letters; prefix and word matches rank first, then scattered matches that begin a word), Up and Down to choose, Enter to run, Escape to close. While it is open it is modal: tab shortcuts (Ctrl+Tab, Alt+number, Ctrl+W and moving tabs) do nothing behind it. Only commands that do something in the current state are listed (Close tab only while Chat is on screen); nothing from a workspace appears unless the account is unlocked. When the palette closes, focus returns to the conversation's composer.
- **Widths.** The layout comes from the window width, so a tiling compositor's halves and quarters work:

  | Window | Sidebar | Thread modal |
  | --- | --- | --- |
  | Wide (1100 dp or more) | Inline, resizable (168 to 380 dp, at most 40 % of the window) | Card, at most 1120 dp wide |
  | Medium (720 to 1100 dp, e.g. half a 1920 px screen) | Inline | Card, window width less 96 dp |
  | Compact (under 720 dp, e.g. a quarter tile) | Overlay (Ctrl+Shift+S), closed with Escape | Card from 600 dp; the whole window below |

## Shortcuts added in M2

| Shortcut | Action |
| --- | --- |
| Ctrl+K | Command palette |
| Ctrl+T | Open a conversation in a new tab (palette) |
| Ctrl+W | Close the tab in front (only while Chat is shown) |
| Ctrl+Tab, Ctrl+Page Down | Next tab |
| Ctrl+Shift+Tab, Ctrl+Page Up | Previous tab |
| Alt+1 … Alt+9 | The numbered tab |
| Ctrl+Shift+Page Up / Page Down | Move the tab in front left or right |
| Ctrl+Backslash | Hide or show the thread modal |
| Escape | Close the thread or New thread modal, Settings or Diagnostics |
| F6 | Also cycles into the thread modal when it is on screen |

The M1A shortcuts are unchanged (Ctrl+1 to Ctrl+9 sections, Ctrl+Shift+H Home, Ctrl+[ Back, Ctrl+Shift+S sidebar, Ctrl+, Settings, Ctrl+R Refresh, Ctrl+Shift+L Lock, text size). Settings › Keyboard shortcuts lists them all.

## How it works

- **One session owner.** `LinuxSession` remains the only owner of the account, its workspaces and what is in front. It runs one observer for the conversation in front, one for the thread modal and one for the conversation inbox of the workspace in front (a live query on the conversation tables, mapped to names from the workspace's people directory). Tabs that are not in front run no queries and hold IDs only. Switching tabs uses the same path as opening a channel, so drafts, the outbox, live updates and the Lock gate behave as before.
- **Layout storage.** The tabs, and each channel tab's panel thread, are a `WorkspaceLayout` (`core/.../workspace/WorkspaceLayout.kt`). It is saved as IDs only, as a state row inside that workspace's own partition, which is scoped to server, account, application and workspace. Another account or workspace never reads it, and it is read and written only while the session is unlocked. A saved layout is decoded defensively: oversized, unreadable or unknown-schema data is ignored. Before use it is checked against the workspace's channels: unknown channels, malformed IDs and duplicates are dropped, and there are at most 12 tabs. Pane widths and the collapsed state are device-local preferences (`UiPreferences`), clamped when read.
- **Lock.** Lock seals the session as before. The locked state has no tabs and no panel, the palette closes and cannot be reopened over the lock screen, and the lock screen replaces the whole window. Unlock returns to the tab that was in front, with its panel thread and both drafts, and live updates resume.
- **Workspace switch.** Each workspace restores its own tabs; nothing is carried across. The panel closes on a switch.
- **Pane plan.** `PanePlan.of` (`core/.../Panes.kt`) is a pure function of the shell state and the window width, tested at quarter, half and full widths. Since build 7 the desktop uses only its sidebar part; its panel part is kept for the saved preferences and its tests.

## Deliberate differences from the Mac

- The Mac has no conversation tabs; its tabs are artefact tabs in a thread's workspace and browser tabs (⌘T). On Linux, Ctrl+T opens a conversation tab because there is no in-app browser yet. If the browser arrives (M1C parity gap), its shortcut needs a new decision.
- The Mac keeps one main window plus separate document, canvas, browser and settings windows. Linux keeps one main window, plus the M1C artefact viewer windows.

## Gaps (not in this build)

- **Multiple windows.** There is no second main window, no "open conversation in a new window", no tab tear-off and no per-window layout. Desktop multi-window needs one session owner shared by several windows, each with its own front conversation and observers, and a rule for which window's layout is restored. This is not designed yet.
- **Window geometry.** The window's size and position are not saved; the compositor decides them (on Omarchy, Hyprland tiles the window). Pane widths, tabs and the panel are restored.
- **Thread artefact tabs** (the Mac's documents, whiteboards and HTML beside a thread), Search (⌘F), Notifications and the in-app browser are not in this build.
- **Tab drag-and-drop reordering** is not built; use Ctrl+Shift+Page Up and Page Down.
- Unread state in tabs comes from the channel's unread flag; thread tabs show no unread state.
- The agent-member live-delivery gap recorded for build 3 is unchanged. It is an NStack participation rule, not a Linux defect.

## Verify

- `./gradlew :core:test --tests '*WorkspaceLayoutTest*' --tests '*PanesTest*' --tests '*CommandPaletteTest*' --tests '*KeymapTest*' --tests '*LinuxSessionTest*'`
- `./gradlew :desktop:test --tests '*WorkspaceUiTest*'` runs the workspace at 1400, 1280, 1200, 960 and 480 px windows, including the thread modal sizes, the inbox and the Deck. Set `AMBULANDO_SCREENSHOT_DIR=<dir>` to save PNGs of each layout for review. Without it, nothing is written.
