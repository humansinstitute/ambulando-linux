# Desktop App Agent Instructions

`desktop/` holds the Compose Desktop application: windows, navigation, screens, theming and view models. Read the root `AGENTS.md` first.

## Rules for this directory

- **Kotlin Compose Desktop (JVM) only.** No web views embedding the product UI, no Electron, no second UI toolkit.
- **Behaviour follows the Mac app** in `~/code/ambulando/native-ip` as the functional reference. Before implementing a screen, read the Mac equivalent and note in the commit or doc any deliberate difference.
- **Local state only in the UI.** Composables observe state exposed by `core/` through view models and flows. A composable must never call the network, a signer or a crypto routine directly, and must never block on them.
- **Dependency direction:** `desktop` depends on `core` and `integration` interfaces. `core` never depends on `desktop`.
- **Linux fit:** respect the desktop's tiling and floating behaviour, system dark/light preference, HiDPI scaling and keyboard-first operation. Omarchy runs a Wayland compositor; do not assume X11. Do not hardcode window geometry, paths or home directories; use XDG locations through `integration/`.
- **No secrets in UI state or logs.** Never log keys, tokens, decrypted protected content or grant material.
- **Accessibility:** every interactive element needs a text label or content description and must be reachable by keyboard.

## Verify

- `grep -rEn 'import .*(okhttp3|java\.net\.http|sqlite)' desktop/src` prints nothing; those belong in `core/`.
- Once a Gradle project exists, `./gradlew :desktop:test` passes headless, and a task-owned run on a real Omarchy target is reported separately from headless results.
- Screens affected by a change were compared against the Mac reference and the result is recorded in the handoff.
