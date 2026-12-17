# Core Module Agent Instructions

`core/` holds portable, UI-free Kotlin/JVM logic: identity and signing, the NStack client, sync engine, local SQLite store and domain codecs. Read the root `AGENTS.md` first.

## Rules for this directory

- **No UI or OS dependencies.** Nothing here may import Compose, AWT/Swing, `java.awt`, `android.*` or Linux-specific APIs. Desktop and platform behaviour is reached through interfaces implemented in `desktop/` or `integration/`.
- **JVM 21 toolchain**, Kotlin JVM plus kotlinx serialization and coroutines, as in `~/code/ambulando/android/core`.
- **Consume Android `core` as a pinned, read-only dependency; do not copy its source here.** Use either a Gradle source dependency (composite or included build) on a snapshot of `android` at a recorded commit, or a published artefact at a pinned version, as described in `docs/android-core-reuse.md`. Never edit, build into or write outputs inside `~/code/ambulando/android`; build outputs go to this repository's ignored directories. Changing the pin is a reviewed commit that names the old and new Android commit.
- Linux-only logic lives in `studio.otherstuff.ambulando.linux.core` and wraps Android `core` through its interfaces (for example `VaultSecretStore`). Wire formats, SQLite schemas and test vectors stay byte-compatible with Android and Mac because they come from the same pinned code.
- Before relying on an Android `core` package, run its tests (including the shared fixtures in `android/test-fixtures/kotlin`) on a plain JVM at the pinned commit. Never rely on untested crypto or sync code. Report gaps to the Android owner instead of patching around them here.
- **Cryptography:** use the libraries Android `core` uses (secp256k1 and BouncyCastle). Never write custom primitives or hardcode keys. Signers must be injectable so tests use fixtures and the app uses the real keyring.
- **Persistence and sync:** preserve the E1 rules in the root file. A local edit and its outbox entry commit in one SQLite transaction. Schema changes must not alter released shapes; follow `android/docs/app-schema-installation-profiles.md`.
- **Determinism:** no wall-clock, random or network access without an injected provider, so tests are reproducible.

## Verify

- `grep -rEn 'import (android|java\.awt|javax\.swing|androidx\.compose)' core/src` prints nothing.
- `./gradlew :core:test` passes on a plain JVM with no display and no network.
- `git ls-files core/src | grep -c 'studio/otherstuff/ambulando/core/'` prints 0: no Android `core` source is copied into this repository.
- Every commit that changes the Android `core` pin names the old and new Android commit.
