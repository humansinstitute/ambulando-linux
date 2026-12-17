# Ambulando Linux

Linux desktop client for Ambulando, built with Kotlin Compose Desktop. Omarchy is the first supported target and Ubuntu the second. The Mac app (`native-ip`) is the functional reference. The Android JVM `core` module is shared logic, consumed read-only at a pinned commit. NStack is the authority for shared records, and Autopilot is the agent runtime.

Status: **M1B, secure chat (build 3).** On top of the M1A shell, you can import your Nostr identity into a PIN-sealed vault whose secrets live in the desktop keyring (Secret Service), sign in to an NStack server, open a workspace, browse its scopes and channels, and read, send and receive chat messages and thread replies. Ambulando stays unlocked across restarts until you lock it, restores your workspace and offers to resume your last conversation. Lock (Ctrl+Shift+L) takes effect at once and shows only a full-screen unlock screen; unlock returns to the live conversation with your draft. Chat has been tested against an in-process NStack fixture and against a disposable local NStack with two synthetic accounts; the keyring, lock screen and a dismissed keyring prompt have been checked in an Ubuntu 24.04 sway VM. Nothing has run on a production NStack channel or on Omarchy. The build number is shown in the sidebar, in Settings › About and in Diagnostics.

**M2 desktop workspace (build 5, local, not yet on a target):** Chat has conversation tabs per workspace (Ctrl+T new, Ctrl+W close, Ctrl+Tab, Alt+1–9). A thread opens in a panel beside its channel with its own draft, or over the conversation in narrow tiled windows. The sidebar and panel resize by drag or keyboard and collapse (Ctrl+Backslash). A command palette (Ctrl+K) reaches tabs, channels, workspaces and commands. Each account's tabs are restored per workspace. Lock still shows only the unlock screen. Tested with offscreen Compose tests at quarter, half and full widths on macOS and in an Ubuntu 24.04 container; see `docs/desktop-workspace.md`. Multiple windows are not supported yet.

**M1C (build 4, local integration, not yet on a target):** Artefacts lists the HTML artefacts of the open channel or workspace from local state. Each opens, as the exact saved revision checked against NStack's digest, in its own sandboxed viewer window beside the app (WebKitGTK 6.0 in a separate process, with no network, storage, bridge, popups or navigation). Viewer windows close on Lock, account or workspace change and when the app quits or crashes. Links clicked in an artefact open in the browser only after you confirm. Agents shows the workspace's Autopilot and its agents read-only, signed by your account; it sends no agent commands. The app UI itself stays Compose. These were tested with an in-process NStack fixture, fakes and a disposable Ubuntu 24.04 container (X11 and headless sway), not yet on a real Omarchy or Ubuntu desktop, a live NStack or a live Autopilot.

## Install (Omarchy or Ubuntu)

```sh
./install.sh --install-deps   # builds on this machine and installs for the current user
./update.sh                   # fast-forward and reinstall later
```

See `packaging/linux/README.md` for what is installed, rollback and the runtime strategy.

## Develop

```sh
./gradlew build          # all modules and tests (JDK 21 required)
./gradlew :desktop:run   # run from the checkout
```

## Documents

- `AGENTS.md`: root agent contract (nested `AGENTS.md` in `core/`, `desktop/`, `integration/`, `packaging/`)
- `docs/architecture.md`: architecture reference, M1B structure and open decisions
- `docs/parity-register.md`: Mac features and their Linux status by milestone
- `docs/android-core-reuse.md`: how Android `core` is consumed at a pinned commit, with test evidence
- `integration/README.md`: the desktop integration adapters and how they were verified
- `docs/build-and-test.md`: build commands, test coverage and its limits
