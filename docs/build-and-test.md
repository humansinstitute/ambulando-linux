# Build and test

## Requirements

- JDK 21 with `jlink` and the `jmods` directory. On Omarchy or Arch: `jdk21-openjdk`. On Ubuntu: `openjdk-21-jdk`, whose headless part contains the jmods. `jpackage` is not needed; Ubuntu's OpenJDK 21 does not ship it.
- Git.
- Network access on the first build, so that Gradle can download the wrapper distribution and the dependencies, and the build can fetch the pinned Android `core` commit from GitHub (or set `AMBULANDO_ANDROID_REPO` to a local Android checkout that contains it).
- At run time, a freedesktop Secret Service and its client: `libsecret` and `gnome-keyring` on Omarchy or Arch, `libsecret-tools` and `gnome-keyring` on Ubuntu. The tests do not need one.
- For the HTML artefact viewer (M1C) at run time: WebKitGTK 6.0 with its GObject introspection data, GTK 4, PyGObject, bubblewrap and xdg-dbus-proxy. Omarchy or Arch: `webkitgtk-6.0 python-gobject bubblewrap xdg-dbus-proxy`; Ubuntu: `gir1.2-webkit-6.0 gir1.2-gtk-4.0 python3-gi bubblewrap xdg-dbus-proxy`. Without them the app runs and Artefacts says what to install; nothing is shown unprotected. The automated tests do not need them.

Gradle uses `JAVA_HOME` (or the `java` on `PATH`) to find JDK 21; the build does not download a JDK. On a Mac development machine without a system JDK, the JetBrains Runtime in Android Studio works: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`.

## Modules

| Module | What it holds | Tests |
| --- | --- | --- |
| `:android-core` | Android's `core`, read-only from a pinned snapshot (`docs/android-core-reuse.md`) | Its own suite, only with `-Pambulando.androidCoreTests=true` |
| `:core` | UI-free shell state, routes, keymap, preferences codec, diagnostics model, build identity, and `LinuxSession` (identity, sign-in, workspaces, chat) | Plain JVM tests; session tests run against Android's in-process NStack fixture with a throwaway key |
| `:integration` | XDG paths, platform and session probe, XDG portal colour scheme, preferences file, Secret Service adapter, artefact viewer launcher (`WebKitArtefactHost` and `artefact-host/artefact-host.py`), OpenURI portal opener | Unit tests with fakes and a fake viewer script; `SecretServiceLiveTest` and `WebKitArtefactHostLiveTest` run only when asked (below) |
| `:desktop` | Compose Desktop window, theme, navigation strip, sidebar and screens | Offscreen Compose UI tests; no display |

`:desktop` depends on `:core` and `:integration`; `:integration` depends on `:core`; `:core` depends on `:android-core`. The version comes from `gradle.properties` (`ambulando.version`, `ambulando.build`). The build writes it, with the Git commit, into `ambulando-build.properties` on the classpath.

## Commands

```sh
./gradlew build                          # compile and run every module's tests
./gradlew :desktop:run                   # start the app from the checkout
./gradlew :desktop:linuxAppImage        # app image (jars, jlink runtime, launcher) in desktop/build/linux-app/ambulando
packaging/linux/tests/install-smoke.sh   # install.sh and update.sh checks in a temporary prefix
bash -n install.sh update.sh packaging/linux/*.sh packaging/linux/tests/*.sh scripts/*.sh
./gradlew -Pambulando.androidCoreTests=true :android-core:test   # Android core's own suite at the pin (several minutes)
```

`AMBULANDO_SCREENSHOT_DIR=<dir> ./gradlew :desktop:test --tests '*WorkspaceUiTest*'` also saves a PNG of each workspace layout for visual review; without the variable nothing is written.

`SecretServiceLiveTest` writes to a real keyring, so it is skipped unless `AMBULANDO_SECRET_SERVICE_TEST` is set. Run it only in a disposable session, never in your own desktop session:

```sh
# A real, throwaway gnome-keyring in a private D-Bus session:
dbus-run-session -- sh -c 'printf %s throwaway | gnome-keyring-daemon --unlock --components=secrets >/dev/null;
  AMBULANDO_SECRET_SERVICE_TEST=available ./gradlew --no-daemon :integration:test --tests "*SecretServiceLiveTest*"'
# No Secret Service at all: every path must fail closed. Unset XDG_RUNTIME_DIR too where a systemd user bus exists.
env -u DBUS_SESSION_BUS_ADDRESS -u XDG_RUNTIME_DIR -u DISPLAY AMBULANDO_SECRET_SERVICE_TEST=absent ./gradlew --no-daemon :integration:test --tests "*SecretServiceLiveTest*"
```

`WebKitArtefactHostLiveTest` opens real viewer windows on the current display, so it is skipped unless `AMBULANDO_LIVE_VIEWER=1`. Run it through its script on a disposable machine or a test account, with the viewer packages installed and synthetic content only:

```sh
packaging/linux/tests/artefact-host-live.sh            # Wayland or X11: isolation, control, close, app killed
xvfb-run -a packaging/linux/tests/artefact-host-live.sh --input   # X11 only: also real pointer and key input (xdotool)
packaging/linux/tests/artefact-host-live.sh --helper ~/.local/share/ambulando/current/libexec/artefact-host/artefact-host.py
```

It starts a loopback sentinel that logs every request reaching it, then checks that the production viewer sends nothing and exposes no bridge, storage or navigation; that an unprotected control page (test-only `unprotected-control.py`) does reach the sentinel, so the check is sensitive; that the web process runs in its own bubblewrap namespaces with seccomp; that closing from the app ends the viewer and its web processes; and that killing the app process with SIGKILL does too.

`install.sh` runs `test` and `:desktop:linuxAppImage` before it installs. `linuxAppImage` fails with a clear message if the JDK has no `jmods`; the JetBrains Runtime bundled with Android Studio is an example. Use `:desktop:run` on such machines. See `packaging/linux/README.md`.

## What the automated tests cover

- **core:** section order and visibility, numbered shortcuts, bounded back history, compact and wide sidebar behaviour, text size limits, route restore, keymap, preferences round trip with unknown fields, diagnostics redaction and build info parsing.
- **core session** (against the NStack fixture): import and sign-in, workspace discovery and channels; send through the outbox with live receipt; a rejected send kept until removed; a send made offline delivered by Refresh; threads and replies; restart restoring the session, workspace, draft and a resume offer; Lock revoking the session so the next start needs the PIN, even when the app quits straight after Lock; Lock taking effect at once while a request is stalled (one that ignores cancellation), with nothing from a workspace in the locked state, commands refused while locked and the stalled request's late result discarded; unlock returning to the open channel or thread, live again, with the draft typed just before Lock; a draft typed just before a channel switch kept with its own channel, including a keystroke that arrives after the switch; an offline send restored after restart described as waiting to send, then delivered once; import refused without a keyring; mismatched PINs.
- **integration:** XDG fallbacks, Omarchy/Arch/Ubuntu/non-Linux detection, Wayland and XWayland reporting, portal reply parsing and a missing portal, and atomic preference writes with damaged-file recovery. Secret Service: secrets pass only through stdin and stdout, profiles stay apart, service errors are not treated as absent, a store the keyring did not keep fails, a missing client fails with install advice, a vanished vault secret fails closed, a locked keyring whose unlock prompt was dismissed is never read as a missing item (lookup and delete both report it, nothing is stored, the identity stays locked and its items are unchanged), the identity directory is private, and an imported identity unlocks after restart until locked.
- **desktop:** the whole account and chat flow (import, add a workspace, open a channel, send with Enter, live receipt, Lock to a full-screen unlock screen with no strip, sidebar, channel or message behind it, unlock back to the live channel) and the keyring-missing refusal; Home state and build number, keyboard and pointer navigation, Back, compact overlay and Escape, remembered sidebar toggle, F6 focus movement, theme, text size and section settings, Diagnostics content, and restoring the saved section.
- **artefacts and agents (M1C):** viewer policy (CSP identical to the Mac, Android and web clients, guard, window spec, title sanitising, URL refusal and HTTPS-only offers); the controller (open, window limit, boundary change on Lock, account or workspace closing every window, close on exit, refused navigation offered only for a user gesture, external open only after confirmation, a viewer that stops unexpectedly reported); the production sources over a real `LinuxSession` and the NStack fixture (seeded HTML listed from local state, exact bytes read and digest re-checked, a tampered digest refused, non-HTML and unknown IDs refused, a locked account refused, the controller opening the verified HTML and Lock closing its window); Autopilot reads signed by the account for the workspace owner, stored connections checked against the workspace identity, target precedence and failure wording; the viewer launcher with a fake viewer script (environment allowlist, crash, stubborn process, noisy output) and the real helper's refusals before WebKit starts; the OpenURI portal opener; the Artefacts and Agents screens.
- **desktop workspace (M2):** tab rules (focus or replace, new tab after the one in front, 12-tab limit, editor-style closing, wrap-around switching, moving), panel threads kept with their channel tab, validation of a saved layout (unknown, malformed, duplicate and excess tabs dropped; oversized, unreadable and unknown-schema data ignored); pane plans at quarter, half and wide widths with clamped saved widths; palette entries (nothing from a workspace while locked, no commands that would do nothing) and filtering; the new shortcuts. Over the real session and the fixture: tabs with a draft per conversation; the thread panel beside the channel with its own draft and send; opening the panel thread in a tab; Lock with tabs, panel and an unsaved panel draft, then unlock restoring all of it, live again; restart restoring tabs; each workspace keeping its own tabs across switches; an unreadable saved layout ignored. In the UI at 1500, 1400, 1200, 960 and 480 px windows: thread beside or over the conversation, separate drafts, Enter in the panel sends only the thread reply, Ctrl+Backslash collapse and restore, keyboard resizing of both dividers (and the panel moving over the conversation when the sidebar grows), palette and tab shortcuts, Escape, Lock from the open palette leaving no palette, tab, panel, channel or draft text on screen and refusing Ctrl+K over the lock screen, unlock restoring tabs, panel and draft.
- **Mac visual parity (build 8):** `ParityScreensTest` walks every first-run and workspace state at the Mac main window size 1280 × 820, a 900 × 820 half tile and a narrow 760 × 820 window, each in light and dark, and again at 130 % and 175 % text (light 1280, and dark 760 at 175 %). The states are: signed out, signed-out Settings (asserting the last index row, About, is wholly visible at default text or a scroll indicator shows) and its About page, filled form, PIN mismatch, connect, choose a workspace, the Deck and its In progress, the Chat inbox, a channel with a draft, the thread modal, New thread (choosing and composing), the palette, Tasks (list, search, board), Artefacts, Files, Inbox, Goals, Routines, Manage apps, Agents and an agent's details, the workspace menu, the Settings window, the Diagnostics window, locked, and a wrong PIN. The work pages wait until the queued NStack list reads have settled before each capture.
- **work lists (build 8):** table grouping, sorting, search, column data, the Deck's In progress, files with folders opened in place, and the snapshot assembly that leaves out removed, archived and hidden records; the controller following the workspace, clearing on Lock, refreshing only the workspace in front and reporting a store failure without content; the Artefacts table opening only verified HTML through the viewer, and never while the viewer is unavailable. Set `AMBULANDO_SCREENSHOT_DIR` to an ignored directory such as `tmp/docs/handoffs/<task>/` to save the PNGs. Without it nothing is written. The captures use the in-process sample NStack and a throwaway identity created for the test, so they hold no real data.
- **install smoke:** dry run, first install, launcher environment, desktop entry, icons, refusal of the same build without `--reinstall`, upgrade with one retained version, downgrade refusal, invalid build numbers, and `update.sh` fast-forward, dirty-tree and diverged-branch refusal.

## Where they have run

For build 1, every test above passed on macOS (development) and in a disposable Ubuntu 24.04 arm64 container, through the real `install.sh`. `packaging/linux/README.md` has the details.

For build 2 (M1B), on 2026-12-17:

| Where | Result |
| --- | --- |
| macOS arm64, JetBrains Runtime 21.0.9 | `./gradlew build`: core 28, integration 25 (the 3 live keyring tests skipped), desktop 11; no failures. Android `core` at the pin: 2,016 tests, 14 skipped, no failures |
| Ubuntu 24.04.5 arm64 container, OpenJDK 21.0.13.1 | Clean `./gradlew build` with the Android `core` snapshot fetched from GitHub: the same counts, no failures. `SecretServiceLiveTest` against a real gnome-keyring 46.1 passed, and its fail-closed case without a session bus passed. `install.sh` installed build 2; the app started under Xvfb, showed the import screen, and showed the keyring warning when no Secret Service provider was installed |

For build 3, on 2026-12-17:

| Where | Result |
| --- | --- |
| macOS arm64, JetBrains Runtime 21.0.9 | `./gradlew build`: core 34, integration 27 (3 live keyring tests skipped), desktop 11; no failures |
| Disposable local NStack: Tower source `b5227fc` on loopback behind a localhost TLS proxy, its own `WMTemp-build3` Postgres and SeaweedFS containers, Flight Deck PG workspaces A and B, synthetic owner Alice and agent member Bob | The real `LinuxSession` with OkHttp, the event stream and SQLite partitions (keyring in memory): read, send, receive and restart with catch-up; offline retry and a send queued across restart, each stored exactly once; Lock clearing everything from a workspace at once, a channel command refused while locked, unlock back in the channel with the draft typed before Lock, live again; Lock during a stalled request in 1 ms with the late result discarded; Lock then quit needing the PIN; workspace isolation; quick-switch draft; another key refused on retained data. One open finding, identical on build 2: Bob (an agent member) receives no live updates |
| Ubuntu 24.04.5 arm64 sway VM (`install.sh` from the build 3 commit) | Same test counts on Linux. Live keyring tests: real gnome-keyring 3 of 3 run (1 skipped by design), no bus fail-closed passed. The installed app: import, Lock to a full-screen unlock screen, PIN unlock; start with the keyring locked and its unlock prompt cancelled (PIN asked), PIN unlock with the prompt cancelled again (refused, identity kept, items unchanged and the app unlocks from its session once the keyring is unlocked); Lock while the keyring is locked reports that the session item could not be deleted, the next start needs the PIN and removes it |

For build 4 (M1C, local integration on top of build 3), on 2026-12-17:

| Where | Result |
| --- | --- |
| macOS arm64, JetBrains Runtime 21.0.9 | `./gradlew build`: core 83, integration 48 (5 live viewer and 3 live keyring tests skipped), desktop 14; no failures |
| Disposable Ubuntu 24.04.5 arm64 container (verified Ubuntu base, OpenJDK 21.0.13, WebKitGTK 2.52.6, GTK 4.14.5, bubblewrap 0.9.0) | Clean `./gradlew build`: the same counts, no failures (one sibling-source CSP parity check skipped: it needs the sibling checkouts). `install.sh` installed build 4 with the viewer in `libexec/artefact-host`; `--install-deps --dry-run` lists the viewer packages. `artefact-host-live.sh` with the installed helper: on Xvfb (X11) 5 of 5 passed, including real pointer and key input through XTEST (counter 2 → 4); on headless sway (native Wayland) 4 of 4 passed, input skipped (no input devices). Zero sentinel requests from the viewer in both; the unprotected control reached it 11 times in each. The web process had separate mount, net, pid and user namespaces and seccomp on both, and a separate IPC namespace on Wayland (WebKit shares it on X11). The installed app started under sway; `--check` reported the viewer ready there and "no display" without one; closing and killing left no app, viewer or web process |

For build 5 (M2 desktop workspace, local, on top of build 4), on 2026-12-17:

| Where | Result |
| --- | --- |
| macOS arm64, JetBrains Runtime 21.0.9 | `./gradlew build`: core 108, integration 48 (5 live viewer and 3 live keyring tests skipped), desktop 19; no failures. `WorkspaceUiTest` at 1500, 1400, 1200, 960 and 480 px windows |
| Disposable Ubuntu 24.04.5 arm64 container (verified Ubuntu base, OpenJDK 21.0.13.1) | Clean `./gradlew build` in 171 s: core 108 (1 sibling-source CSP check skipped), integration 48 (17 skipped: live keyring and viewer tests, and viewer checks that need packages not installed in this container), desktop 19; no failures. `WorkspaceUiTest` rerun with `AMBULANDO_SCREENSHOT_DIR`: 5 of 5 passed, and the Linux-rendered layouts were reviewed |

After an independent review of the build 5 candidate (macOS, JetBrains Runtime 21), `./gradlew build` gives core 112, integration 48 (8 skipped), desktop 20; no failures. The review added tests for rapid tab switching, Lock in the middle of a switching burst, the thread panel across tab switches, palette modality and the palette's Close tab entry. It fixed two defects: commands issued in quick succession could reach the session's command lane out of order (so the last tab requested did not always end in front), and tab shortcuts acted behind the open palette. The palette's Close tab entry is now offered only while Chat is on screen.

Not run for build 5: the installed app on a desktop session, Omarchy, a real Ubuntu desktop or a live NStack. Hyprland tiling, real pointer dragging of the dividers and the compositor's own key handling (for example Alt+number) are unverified on a target.

The app's own Artefacts screen has not opened an artefact from a live NStack: that needs a signed-in session against a server, which these checks did not use. The controller and session path is covered by the fixture test above, and the viewer by the live test.

`integration/README.md` records the keyring and viewer checks.

## What these tests do not establish

Local tests do not show that the app works on a real Omarchy or Ubuntu desktop, against a live NStack server or with a live Autopilot: the session and UI tests use Android's in-process NStack fixture. Real-session checks (Hyprland tiling, XWayland, the portal colour scheme, HiDPI and the launcher in the app menu) need a machine from the authorised inventory, and their results are recorded separately.

## Cleanup

Build output goes to `build/` directories and `.gradle/`, which Git ignores. Remove them with `./gradlew clean` or by deleting those directories. The Gradle cache in `~/.gradle` is shared with other projects; leave it alone.
