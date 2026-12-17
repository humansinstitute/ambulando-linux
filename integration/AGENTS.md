# Linux Desktop Integration Agent Instructions

`integration/` holds the adapters between Ambulando and the Linux desktop: secret storage, notifications, file pickers and portals, URL scheme handling, autostart, tray or status presence and XDG paths. Read the root `AGENTS.md` first.

## Rules for this directory

- **Interfaces live in `core/` or `desktop/`; implementations live here.** Each adapter has a fake for tests, so no test requires a real session bus or display.
- **Secrets go to the desktop secret service** (freedesktop Secret Service API, for example through GNOME Keyring or KWallet compatible providers). Never store keys, tokens or grants in plain files, `.properties`, preferences or environment variables. If no secret service is available, fail closed with a clear message; do not silently fall back to an unencrypted file.
- **Prefer XDG desktop portals** for file choosers, notifications and opening URLs so behaviour is right under Wayland and sandboxing. Use XDG base directories (`XDG_CONFIG_HOME`, `XDG_DATA_HOME`, `XDG_STATE_HOME`, `XDG_CACHE_HOME`) with the spec's fallbacks.
- **Omarchy first, Ubuntu second.** Every adapter states in its documentation which of the two it was verified on. An adapter verified on only one target says so; do not claim parity from one host.
- **Graceful degradation:** an unavailable portal, bus or tray must not crash the app or block startup. Report the missing capability to the caller.
- **Least privilege:** request no permission, bus name or filesystem access beyond what the adapter uses.
- **No network scanning, no remote hosts, no hardcoded device or user names.** Targets come only from the authorised inventory.

## Verify

- `grep -rEn '(password|secret|nsec|token)\s*=\s*"' integration/src` prints nothing.
- Once a Gradle project exists, `./gradlew :integration:test` passes using fakes only, with no D-Bus session and no display.
- Each adapter's doc names the target (Omarchy, Ubuntu) on which a real-session check was run, and the date.
