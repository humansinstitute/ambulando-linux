# Desktop App Agent Instructions

`desktop/` holds the Compose Desktop application: windows, navigation, screens, theming and view models. Read the root `AGENTS.md` first.

## Rules for this directory

- **Kotlin Compose Desktop (JVM) only.** No web views embedding the product UI, no Electron, no second UI toolkit.
- **One narrow exception: saved artefact content.** A separate, sandboxed GTK 4 + WebKitGTK 6.0 process (`integration/artefact-host/`) may render the saved HTML of an artefact, and nothing else, in its own window. Compose remains the only toolkit for product UI: no Ambulando screens, navigation, controls, dialogs or confirmations may move into that process, and it must never be embedded in the app window. The process must keep all of these, and refuse to show content if any is missing: the shared artefact CSP, the WebKit no-network content filter, refused navigation, popups, permissions and downloads, an ephemeral session with no storage, no script bridge, a verified bubblewrap sandbox for the web process, no inherited credentials, signer or app channel, and a minimal environment. Links leave only as HTTPS, through the system browser, after the person confirms in Compose. Lock, account or workspace change, quit and app crash close every viewer. See decision 7 in `docs/architecture.md`; any widening needs a new decision.
- **Behaviour follows the Mac app** in `~/code/ambulando/native-ip` as the functional reference. Before implementing a screen, read the Mac equivalent and note in the commit or doc any deliberate difference.
- **Local state only in the UI.** Composables observe state exposed by `core/` through view models and flows. A composable must never call the network, a signer or a crypto routine directly, and must never block on them.
- **Dependency direction:** `desktop` depends on `core` and `integration` interfaces. `core` never depends on `desktop`.
- **Linux fit:** respect the desktop's tiling and floating behaviour, system dark/light preference, HiDPI scaling and keyboard-first operation. Omarchy runs a Wayland compositor; do not assume X11. Do not hardcode window geometry, paths or home directories; use XDG locations through `integration/`.
- **No secrets in UI state or logs.** Never log keys, tokens, decrypted protected content or grant material.
- **Accessibility:** every interactive element needs a text label or content description and must be reachable by keyboard.

## Verify

- `grep -rEn 'import .*(okhttp3|java\.net\.http|sqlite)' desktop/src` prints nothing; those belong in `core/`.
- `grep -rEn 'import (javafx\.scene\.web|org\.cef|me\.friwi|com\.teamdev\.jxbrowser)' desktop/src` prints nothing: no embedded web view; artefact HTML renders only in `integration/artefact-host/`.
- `./gradlew :desktop:test` passes headless, and a task-owned run on a real Omarchy target is reported separately from headless results.
- Screens affected by a change were compared against the Mac reference and the result is recorded in the handoff.
