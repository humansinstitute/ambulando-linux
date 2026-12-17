# Ambulando Linux

Linux desktop client for Ambulando, built with Kotlin Compose Desktop. Omarchy is the first supported target and Ubuntu the second. The Mac app (`native-ip`) is the functional reference. The Android JVM `core` module is shared logic, consumed read-only at a pinned commit. NStack is the authority for shared records, and Autopilot is the agent runtime.

Status: **M1A, application shell.** The app opens with the Mac's section navigation, theme, keyboard shortcuts, adaptive sidebar, Settings and Diagnostics. It does not connect to NStack yet, so no section shows workspace data; that arrives in M1B. The build number is shown in the sidebar, in Settings › About and in Diagnostics.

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
- `docs/architecture.md`: architecture reference, M1A structure and open decisions
- `docs/parity-register.md`: Mac features and their Linux status by milestone
- `docs/android-core-reuse.md`: how Android `core` is consumed, with probe evidence
- `docs/build-and-test.md`: build commands, test coverage and its limits
