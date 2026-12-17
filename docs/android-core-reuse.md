# Android core reuse

Ambulando Linux uses the Android JVM `core` module (`~/code/ambulando/android/core`) for identity, NStack transport, sync, the SQLite store and the domain codecs, so that wire formats, schemas and test vectors stay identical across clients. It consumes `core` **read-only, as a pinned dependency**. It never copies the source into this repository and never edits or builds inside the Android checkout.

Status: the approach was checked with a build probe during M1A (below). No production code uses Android `core` yet; M1B wires it in.

## Approach

Preferred: a **Gradle source dependency on a pinned snapshot**. The Linux build includes Android's `core` project, and nothing else, from a snapshot of the `android` repository at a recorded commit. It reads Android's own version catalog (`gradle/libs.versions.toml`), so library versions match Android exactly.

- **Pin:** one recorded Android commit. Changing it is a reviewed commit here that names the old and new commit.
- **Snapshot, not the live checkout:** the build takes `core/`, `gradle/libs.versions.toml` and `test-fixtures/` at the pinned commit (with `git archive`, or a pinned submodule if the owners prefer). Editing the Android working tree therefore cannot change a Linux build, and the build never writes into it.
- **No Android Gradle Plugin:** including the whole Android build (`includeBuild("../android")`) would configure the Android app module, which needs AGP and an Android SDK on every Linux build machine. Including only the `core` project avoids that.
- **Outputs:** build outputs stay in this repository's ignored directories.

Alternative: a **published artefact** (for example `studio.otherstuff.ambulando:core:<version>` in a Maven repository). It is simpler to consume, but the Android owners would have to publish and version it. Choosing it needs their agreement.

Not allowed: copying Android `core` source into `core/src`, or depending on the live `~/code/ambulando/android` working tree.

## Probe evidence (M1A, 2026-12-17)

A scratch build (in ignored `tmp/`) included only Android `core` from a `git archive` snapshot of Android commit `16fb19f65d1f885ce111cf5c861e32360bc03475`, with Android's version catalog and no AGP. It ran under JDK 21 (JetBrains Runtime 21.0.9) on macOS arm64.

- `:core` compiled unchanged.
- First run: 1,851 tests, 1,831 passed, 11 skipped, 9 failed. All nine failures were missing files outside `core/` that tests read as fixtures: `tools/app-schema-baselines/`, `scripts/chief-of-staff/fixtures/` and the `app/src/main/kotlin` sources, which one inventory test scans as text.
- With those paths added to the snapshot, the four affected test classes (28 tests) all passed.

So the snapshot must include `core/`, `test-fixtures/`, `gradle/libs.versions.toml`, `tools/app-schema-baselines/`, `scripts/chief-of-staff/fixtures/` and, for that one test, `app/src/main/kotlin`. Ask the Android owners to keep `core`'s test inputs inside `core/` or `test-fixtures/` so the snapshot can stay narrow.

The same snapshot, with those paths included, also ran in an Ubuntu 24.04.5 arm64 container under the distribution's OpenJDK 21: 1,851 tests, 0 failures, 11 skipped. So the bundled secp256k1 JNI and `androidx.sqlite` natives load on Linux arm64. The Android repository's Gradle JVM settings must be carried over (3 GB heap for Gradle and the Kotlin daemon); with the 512 MB default, the compiler runs out of memory on this module.

## Points to resolve in M1B

1. **Pin mechanism:** a `git archive` snapshot taken by a checked-in script, or a pinned Git submodule. Agree this with the Android owner.
2. **Catalog sharing:** this repository has its own `libs` catalog. With an included `core` project, Android's catalog must be the one its build script sees. Either import Android's catalog as the main `libs` catalog and add the Linux entries, or give the Linux catalog another name.
3. **Determinism rule:** `core/AGENTS.md` requires injected clocks and randomness for Linux code. Android `core` calls `Instant.now`, `System.currentTimeMillis` and `SecureRandom` directly in several packages. Assess each package's tests before relying on it, and raise any gap with the Android owner.
4. **Secret storage:** Android `core`'s `VaultSecretStore` interface is the seam for the freedesktop Secret Service adapter in `integration/`. It fails closed when no secret service is available.
5. **Linux natives:** confirmed on arm64 (container). Confirm on Omarchy (x86_64).
