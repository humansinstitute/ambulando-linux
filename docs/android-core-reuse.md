# Android core reuse

Ambulando Linux uses the Android JVM `core` module for identity, NStack transport, sync, the SQLite store and the domain codecs, so that wire formats, schemas and test vectors stay identical across clients. It consumes `core` **read-only, at a pinned commit**. It never copies the source into this repository and never edits, builds in or writes outputs into an Android checkout.

Status (M1B, build 2): production code uses Android `core` through the pinned snapshot described below.

## Mechanism

- **Pin:** `gradle/android-core.properties` records one Android commit (`android.core.commit`) and the repository it comes from. Changing the pin is a reviewed commit here that names the old and new commit.
- **Snapshot:** `scripts/android-core-snapshot.sh` places a `git archive` of the pinned commit in the ignored `build/android-core/<commit>/` and prints that path. It takes only `core/`, `test-fixtures/`, `gradle/libs.versions.toml`, and the paths `core`'s tests read: `tools/app-schema-baselines/`, `scripts/chief-of-staff/fixtures/` and `app/src/main/kotlin` (one inventory test scans the app sources as text). Nothing is compiled from `app/`.
  - The commit comes from the checkout named by `AMBULANDO_ANDROID_REPO`, if that checkout contains it. Otherwise the script makes a shallow fetch of that single commit from the recorded repository into a temporary bare repository, which it then deletes. The working tree of an Android checkout is never read, so concurrent edits there cannot change a Linux build.
  - A complete snapshot is reused; an interrupted one is replaced.
- **Build:** `settings.gradle.kts` runs the script during configuration, includes the snapshot's `core` as the project `:android-core`, and builds it without the Android Gradle Plugin. The Linux catalog (`gradle/linux.versions.toml`, imported as `libs`) takes Kotlin, coroutines, serialization, OkHttp, secp256k1, BouncyCastle, `androidx.sqlite` and JUnit versions from Android's own catalog at the pin, so library versions match Android exactly.
- **Tests:** `./gradlew build` does not run Android `core`'s own suite (it takes several minutes and needs a 3 GB heap). Run it at the pin with:

  ```sh
  ./gradlew -Pambulando.androidCoreTests=true :android-core:test
  ```

  Run it whenever the pin changes, and record the result below.

The first build needs network access to GitHub to fetch the pinned commit, unless `AMBULANDO_ANDROID_REPO` points at a checkout that already has it.

## Current pin

`8f36ed8d531472bf0fcdbfcb7f651720ee91afcd` (Android `main` on GitHub, 2026-12-17). The M1A probe used `16fb19f65d1f885ce111cf5c861e32360bc03475`, which was never published; M1B moved to the published commit so every build machine can fetch it.

Test results at this pin, 2026-12-17:

| Where | JDK | Tests | Skipped | Failed |
| --- | --- | --- | --- | --- |
| macOS arm64 (development) | JetBrains Runtime 21.0.9 | 2,016 | 14 | 0 |

The Ubuntu container run for M1B builds against the same snapshot; its results are in `docs/build-and-test.md`.

## What Linux uses

| Android `core` API | Linux use |
| --- | --- |
| `IdentityService`, `VaultSecretStore`, `SessionKeyStore` | PIN-sealed vault and trusted-device session; the stores are the Secret Service adapters in `integration/` |
| `WorkspaceRuntimes`, `WorkspaceRuntime`, `RuntimeEnvironment`, `WorkspaceStorePool` | One isolated store, outbox and live stream per server, account, namespace and workspace |
| `WorkspaceSync` (`checkDescriptor`, `connect`, `discover`), `catchUpChannel`, `refreshThread` | Sign-in to a server, workspace discovery, targeted channel and thread fetches |
| `LocalStore.liveQuery`, `channelFeed`, `threadMessages`, `NavSnapshot`, `WorkspaceCatalog`, `WorkspacePreferences` | Screens observe the local store; navigation and the last conversation are restored from it |
| `OutboxSender`, `ChatTarget`, `Draft`, `captureDraft` | Drafts, sending, retry and removal through the durable outbox |
| `OkHttpTransport`, `OkHttpEventStreamTransport`, `ObservedTransport`, `SyncEngine` | NIP-98 signed HTTPS and the server-sent event stream, with bounded concurrency |
| `SampleTower` (test fixture) | An in-process NStack used by Linux tests |

The Linux layer (`studio.otherstuff.ambulando.linux.core.session.LinuxSession`) only composes these. It adds no cryptography, wire format or schema of its own.

## Rules that still apply

- Not allowed: copying Android `core` source into `core/src`, or depending on an Android working tree.
- **Determinism:** `core/AGENTS.md` requires injected clocks and randomness for Linux code. Android `core` calls `Instant.now`, `System.currentTimeMillis` and `SecureRandom` directly in several packages; Linux relies on its own tests for those packages and adds no direct calls of its own.
- Ask the Android owners to keep `core`'s test inputs inside `core/` or `test-fixtures/`, so the snapshot can stay narrow.
- **Linux natives:** the bundled secp256k1 JNI and `androidx.sqlite` natives load on Linux arm64 (container). Confirm on Omarchy (x86_64).
