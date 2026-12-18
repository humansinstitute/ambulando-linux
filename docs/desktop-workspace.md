# Desktop workspace (M2, build 5; restyled in build 6)

In Chat, the open workspace now has conversation tabs. A thread opens in a panel beside its channel. The sidebar and the panel can be resized and collapsed. A command palette (Ctrl+K) reaches every tab, channel, workspace and shell command. Each account keeps the tabs of each workspace separately, and the layout follows the window's width so tiled windows stay usable. Status: source-complete and tested locally (offscreen Compose tests on macOS and in a disposable Ubuntu 24.04 container). It has not run on Omarchy or on a real Ubuntu desktop.

## What you can do

- **Tabs.** Each tab is a channel, or a thread of a channel. Choosing a channel in the sidebar or the palette brings its tab forward if one is open; otherwise the channel replaces the conversation in the tab in front. To open a conversation in a new tab, press Ctrl+T (the palette in "new tab" mode) or choose **+** at the end of the tab strip. Up to 12 tabs; a 13th is refused with a message rather than closing one silently. Tabs show unread channels with a dot.
- **Thread panel.** "N replies" under a post opens the thread beside the channel. The thread has its own messages, live updates, unsent replies and composer. Its draft belongs to the thread, and the channel's composer keeps the channel's draft. The panel can be collapsed (Ctrl+Backslash, or ›), shown again (Ctrl+Backslash or **Show thread**), closed (×) or moved into a tab of its own (⇱). A channel tab remembers the thread it had open beside it.
- **Resizing.** The sidebar and the thread panel have dividers. Drag them, or focus them with Tab and use Left and Right (Shift for larger steps). The widths and the collapsed state are saved.
- **Command palette.** Ctrl+K lists the workspace's open tabs, its channels and direct messages, the account's other enabled workspaces, and the shell's commands with their shortcuts. Type to filter (in-order letters; prefix and word matches rank first), Up and Down to choose, Enter to run, Escape to close. While it is open it is modal: tab shortcuts (Ctrl+Tab, Alt+number, Ctrl+W and moving tabs) do nothing behind it. Only commands that do something in the current state are listed (Close tab only while Chat is on screen); nothing from a workspace appears unless the account is unlocked. When the palette closes, focus returns to the conversation's composer.
- **Widths.** The layout comes from the window width, so a tiling compositor's halves and quarters work:

  | Window | Sidebar | Thread panel |
  | --- | --- | --- |
  | Wide (1100 dp or more) | Inline, resizable (168 to 380 dp, at most 40 % of the window) | Beside the conversation, resizable (300 to 640 dp) |
  | Medium (720 to 1100 dp, e.g. half a 1920 px screen) | Inline | Beside when the conversation keeps at least 360 dp; otherwise over it |
  | Compact (under 720 dp, e.g. a quarter tile) | Overlay (Ctrl+Shift+S), closed with Escape | Over the conversation, with **Back to #channel**; Escape returns |

  When there is not room for both, the panel covers the conversation; neither pane is squeezed below its minimum.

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
| Ctrl+Backslash | Collapse or show the thread panel |
| F6 | Now also cycles into the thread panel when it is on screen |

The M1A shortcuts are unchanged (Ctrl+1 to Ctrl+9 sections, Ctrl+Shift+H Home, Ctrl+[ Back, Ctrl+Shift+S sidebar, Ctrl+, Settings, Ctrl+R Refresh, Ctrl+Shift+L Lock, text size). Settings › Keyboard shortcuts lists them all.

## How it works

- **One session owner.** `LinuxSession` remains the only owner of the account, its workspaces and what is in front. It runs one observer for the conversation in front and one for the thread panel. Tabs that are not in front run no queries and hold IDs only. Switching tabs uses the same path as opening a channel, so drafts, the outbox, live updates and the Lock gate behave as before.
- **Layout storage.** The tabs, and each channel tab's panel thread, are a `WorkspaceLayout` (`core/.../workspace/WorkspaceLayout.kt`). It is saved as IDs only, as a state row inside that workspace's own partition, which is scoped to server, account, application and workspace. Another account or workspace never reads it, and it is read and written only while the session is unlocked. A saved layout is decoded defensively: oversized, unreadable or unknown-schema data is ignored. Before use it is checked against the workspace's channels: unknown channels, malformed IDs and duplicates are dropped, and there are at most 12 tabs. Pane widths and the collapsed state are device-local preferences (`UiPreferences`), clamped when read.
- **Lock.** Lock seals the session as before. The locked state has no tabs and no panel, the palette closes and cannot be reopened over the lock screen, and the lock screen replaces the whole window. Unlock returns to the tab that was in front, with its panel thread and both drafts, and live updates resume.
- **Workspace switch.** Each workspace restores its own tabs; nothing is carried across. The panel closes on a switch.
- **Pane plan.** `PanePlan.of` (`core/.../Panes.kt`) is a pure function of the shell state and the window width, tested at quarter, half and full widths.

## Deliberate differences from the Mac

- The Mac shows a thread as a focused popout over Chat. Linux shows it beside the channel when there is room, because tiling compositors give wide, short windows. In narrow windows the panel covers the conversation, which is close to the Mac popout.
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
- `./gradlew :desktop:test --tests '*WorkspaceUiTest*'` runs the workspace at 1500, 1400, 1200, 960 and 480 px windows. Set `AMBULANDO_SCREENSHOT_DIR=<dir>` to save PNGs of each layout for review. Without it, nothing is written.
