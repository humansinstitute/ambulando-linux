# Core Module Agent Instructions

`core/` holds portable, UI-free Kotlin/JVM logic: identity and signing, the NStack client, sync engine, local SQLite store and domain codecs. Read the root `AGENTS.md` first.

## Rules for this directory

- **No UI or OS dependencies.** Nothing here may import Compose, AWT/Swing, `java.awt`, `android.*` or Linux-specific APIs. Desktop and platform behaviour is reached through interfaces implemented in `desktop/` or `integration/`.
- **JVM 21 toolchain**, Kotlin JVM plus kotlinx serialization and coroutines, as in `~/code/ambulando/android/core`.
- **Reuse from Android `core` is copy-with-provenance, not a link.** Siblings are read-only and there is no shared build. When adopting a package, record the source path and the source commit hash in the commit message, and keep wire formats, SQLite schemas and test vectors byte-compatible with Android and Mac.
- Before adopting a package, check it has no `android.*` imports and that its tests (including shared fixtures in `android/test-fixtures/kotlin`) can run on a plain JVM. Prefer adopting packages with their tests; never adopt untested crypto or sync code.
- **Cryptography:** use the libraries Android `core` uses (secp256k1 and BouncyCastle). Never write custom primitives or hardcode keys. Signers must be injectable so tests use fixtures and the app uses the real keyring.
- **Persistence and sync:** preserve the E1 rules in the root file. A local edit and its outbox entry commit in one SQLite transaction. Schema changes must not alter released shapes; follow `android/docs/app-schema-installation-profiles.md`.
- **Determinism:** no wall-clock, random or network access without an injected provider, so tests are reproducible.

## Verify

- `grep -rEn 'import (android|java\.awt|javax\.swing|androidx\.compose)' core/src` prints nothing.
- Once a Gradle project exists, `./gradlew :core:test` passes on a plain JVM with no display and no network.
- Every adopted package's commit message names its Android source path and commit.
