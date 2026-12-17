# Build and test

## Requirements

- JDK 21 with `jlink` and the `jmods` directory. On Omarchy or Arch: `jdk21-openjdk`. On Ubuntu: `openjdk-21-jdk`, whose headless part contains the jmods. `jpackage` is not needed; Ubuntu's OpenJDK 21 does not ship it.
- Git.
- Network access on the first build, so that Gradle can download the wrapper distribution and the dependencies.

Gradle uses `JAVA_HOME` (or the `java` on `PATH`) to find JDK 21; the build does not download a JDK.

## Modules

| Module | What it holds | Tests |
| --- | --- | --- |
| `:core` | UI-free shell state, routes, keymap, preferences codec, diagnostics model and build identity | Plain JVM unit tests |
| `:integration` | XDG paths, platform and session probe, XDG portal colour scheme, preferences file | Unit tests with fakes; no D-Bus or display |
| `:desktop` | Compose Desktop window, theme, navigation strip, sidebar and screens | Offscreen Compose UI tests; no display |

`:desktop` depends on `:core` and `:integration`; `:core` depends on neither. The version comes from `gradle.properties` (`ambulando.version`, `ambulando.build`). The build writes it, with the Git commit, into `ambulando-build.properties` on the classpath.

## Commands

```sh
./gradlew build                          # compile and run every module's tests
./gradlew :desktop:run                   # start the app from the checkout
./gradlew :desktop:linuxAppImage        # app image (jars, jlink runtime, launcher) in desktop/build/linux-app/ambulando
packaging/linux/tests/install-smoke.sh   # install.sh and update.sh checks in a temporary prefix
bash -n install.sh update.sh packaging/linux/*.sh packaging/linux/tests/*.sh
```

`install.sh` runs `test` and `:desktop:linuxAppImage` before it installs. `linuxAppImage` fails with a clear message if the JDK has no `jmods`; the JetBrains Runtime bundled with Android Studio is an example. Use `:desktop:run` on such machines. See `packaging/linux/README.md`.

## What the automated tests cover

- **core:** section order and visibility, numbered shortcuts, bounded back history, compact and wide sidebar behaviour, text size limits, route restore, keymap, preferences round trip with unknown fields, diagnostics redaction and build info parsing.
- **integration:** XDG fallbacks, Omarchy/Arch/Ubuntu/non-Linux detection, Wayland and XWayland reporting, portal reply parsing and a missing portal, and atomic preference writes with damaged-file recovery.
- **desktop:** Home state and build number, keyboard and pointer navigation, Back, compact overlay and Escape, remembered sidebar toggle, F6 focus movement, theme, text size and section settings, Diagnostics content, and restoring the saved section.
- **install smoke:** dry run, first install, launcher environment, desktop entry, icons, refusal of the same build without `--reinstall`, upgrade with one retained version, downgrade refusal, invalid build numbers, and `update.sh` fast-forward, dirty-tree and diverged-branch refusal.

## Where they have run

For build 1, every test above passed on macOS (development) and in a disposable Ubuntu 24.04 arm64 container, through the real `install.sh`. `packaging/linux/README.md` has the details.

## What these tests do not establish

Local tests do not show that the app works on a real Omarchy or Ubuntu desktop. Real-session checks (Hyprland tiling, XWayland, the portal colour scheme, HiDPI and the launcher in the app menu) need a machine from the authorised inventory, and their results are recorded separately.

## Cleanup

Build output goes to `build/` directories and `.gradle/`, which Git ignores. Remove them with `./gradlew clean` or by deleting those directories. The Gradle cache in `~/.gradle` is shared with other projects; leave it alone.
