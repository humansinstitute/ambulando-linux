# Linux install from source

`install.sh` builds Ambulando from this checkout on the machine that will run it and installs it for the current user. `update.sh` fast-forwards the checkout and runs `install.sh`. The root `install.sh` and `update.sh` call these scripts.

Omarchy is the first supported target and Ubuntu the second. This is a source install, not a distribution package. An Arch package for Omarchy comes after this install has launched on a real Omarchy machine; a Ubuntu `.deb` comes after that.

## Use

```sh
git clone https://github.com/humansinstitute/ambulando-linux.git
cd ambulando-linux
./install.sh --install-deps   # first time; asks for sudo to install the JDK and git
./update.sh                   # later: fast-forward and reinstall
```

| Option | Effect |
| --- | --- |
| `--install-deps` | Installs the build and runtime dependencies after showing the command (safe to repeat; existing packages are kept). Omarchy and Arch: `pacman -S --needed jdk21-openjdk git libglvnd fontconfig libsecret gnome-keyring webkitgtk-6.0 python-gobject bubblewrap xdg-dbus-proxy`. Ubuntu: `apt-get install openjdk-21-jdk git libegl1 libgl1 fontconfig libsecret-tools gnome-keyring gir1.2-webkit-6.0 gir1.2-gtk-4.0 python3-gi bubblewrap xdg-dbus-proxy`. |
| `--skip-tests` | Builds without running the automated tests. |
| `--reinstall` | Allows reinstalling the build number that is already active. |
| `--prefix DIR` | Installs under `DIR/share` and `DIR/bin` instead of the user locations. |
| `--app-image DIR` | Installs a prebuilt app image instead of building. Used by the tests. |
| `--dry-run` | Shows the steps and changes nothing. |

## What gets installed

| Path | Contents |
| --- | --- |
| `$XDG_DATA_HOME/ambulando/versions/<version>-<build>/` | App image with its own Java 21 runtime, plus `INSTALL_INFO` (version, build, commit, target, time) |
| `$XDG_DATA_HOME/ambulando/current` | Link to the active version, switched with a single rename |
| `…/versions/<version>-<build>/libexec/artefact-host/artefact-host.py` | The sandboxed HTML artefact viewer (M1C), run by the app as `python3 -I`; not executable on its own |
| `~/.local/bin/ambulando` | Launcher that runs the active version |
| `$XDG_DATA_HOME/applications/studio.otherstuff.ambulando.desktop` | App menu entry (Omarchy's launcher and GNOME both read it) |
| `$XDG_DATA_HOME/icons/hicolor/{256x256,512x512}/apps/studio.otherstuff.ambulando.png` | Icon |

`$XDG_DATA_HOME` defaults to `~/.local/share`. Nothing is written outside the user's home directory except by `--install-deps`. The app keeps its own settings in `$XDG_CONFIG_HOME/ambulando`, and its account data (the sealed identity vault and the cached workspace stores) beside the versions in `$XDG_DATA_HOME/ambulando`, which it makes private (mode 0700). The scripts touch only `versions/` and `current` there: reinstalling and updating leave settings and account data alone.

## Safety rules the scripts follow

- **Version source:** `gradle.properties` (`ambulando.version`, `ambulando.build`). A lower build than the active one is refused. The same build is refused unless `--reinstall` is passed.
- **Atomic switch:** each build is staged, checked and then moved into `versions/` before `current` changes, so a failed build leaves the previous version active.
- **Rollback:** the previous version is kept. To roll back, point `current` at it: `ln -sfn versions/<version>-<build> ~/.local/share/ambulando/current`. Older versions are removed.
- **Updates:** `update.sh` only fast-forwards. Local commits, uncommitted changes to tracked files or a diverged branch stop the update.
- **No secrets:** the scripts handle no keys or tokens.

## Runtime strategy

The app image (`:desktop:linuxAppImage`) holds the app's jars, a private Java 21 runtime that `jlink` builds from the build JDK's `jmods`, and a launcher script. The installed app does not need a system Java. The build does, which is why JDK 21 with `jmods` is a build dependency. `jpackage` is not used, because Ubuntu's OpenJDK 21 packages do not include it.

Since build 2 the app keeps the identity in the desktop's Secret Service through libsecret's `secret-tool` (Omarchy/Arch package `libsecret`, Ubuntu `libsecret-tools`) and needs a running Secret Service provider such as GNOME Keyring. Without them the app starts but refuses to store an identity; it never falls back to a file. `install.sh` warns when `secret-tool` is missing. The first build also needs network access to fetch the pinned Android `core` commit from GitHub (see `docs/android-core-reuse.md`).

Other runtime dependencies come from the desktop: an X11 display, or XWayland under Wayland, plus fontconfig and the EGL and OpenGL libraries (`libEGL.so.1`, `libGL.so.1`) that the Compose renderer loads. Software rendering works. `install.sh` warns if those libraries are missing. The launcher sets `_JAVA_AWT_WM_NONREPARENTING=1`; tiling compositors such as Hyprland need it or Java windows can stay blank. The window class is `ambulando`, for Hyprland window rules and `StartupWMClass`.

Since build 4 the app opens HTML artefacts in a separate viewer process: the system `python3` with PyGObject, GTK 4 and WebKitGTK 6.0, with WebKit's bubblewrap sandbox for the web content (packages above). The viewer is the only non-Compose window and renders only an artefact's own HTML. If any of these is missing, or no display is reachable, the viewer refuses to start and Artefacts says what to install; `install.sh` warns when bubblewrap or the WebKitGTK 6.0 bindings are missing. The viewer runs natively on Wayland, or on X11.

Before showing content, the viewer checks that bubblewrap can actually create its sandbox. Ubuntu 24.04 and later restrict unprivileged user namespaces through AppArmor (`kernel.apparmor_restrict_unprivileged_userns`), which can stop the sandbox from starting. In that case the viewer refuses to open, and Artefacts reports that the sandbox is blocked. Ambulando never changes that policy and never shows content without the sandbox. Whether to allow user namespaces for bubblewrap or WebKitGTK, for example with an AppArmor profile from the distribution, is the machine owner's decision.

Native Wayland is not supported yet for the main window; the app runs through XWayland. Notifications and URL handling are not used yet (see Diagnostics in the app).

## Verification status

Results for build 1 (M1A, 2026-12-17). A container is not a desktop session: it has no compositor, GPU or portal.

| Check | Where | Result |
| --- | --- | --- |
| `tests/install-smoke.sh` (install logic with a stub app image) | macOS development machine (BSD tools) and Ubuntu 24.04 arm64 container (GNU tools) | 25 of 25 passed on both |
| Full `./install.sh` build on target | Disposable Ubuntu 24.04.5 arm64 container with the distribution's `openjdk-21-jdk` | All 41 tests passed; app image built and installed in 87 s; 105 MB installed; `--version` reports build 1; a second run refused the same build; `desktop-file-validate` passed |
| Launch under Xvfb | Same container | Window mapped with class `ambulando`. Ctrl+2, Ctrl+Shift+D, Ctrl+, and Ctrl+Shift+S worked through real keyboard events. The compact overlay appeared at 600 px. Preferences were saved. Rendering used Skia's software fallback because Xvfb has no GL. |
| Real Omarchy desktop (Hyprland, x86_64) | Not yet run | **Blocked:** no Omarchy machine in the authorised inventory |
| Real Ubuntu desktop | Not yet run | **Blocked:** no Ubuntu machine in the authorised inventory |

Results for build 2 (M1B, 2026-12-17), in a disposable Ubuntu 24.04.5 arm64 container (the official Ubuntu base image, verified against its published SHA-256 sums):

| Check | Result |
| --- | --- |
| Clean `./gradlew build`, Android `core` fetched from GitHub at the pin | Passed in about 2 minutes: core 28, integration 25 (3 live keyring tests skipped), desktop 11 |
| `SecretServiceLiveTest` with gnome-keyring 46.1 in a private D-Bus session, and without a session bus | Passed in both modes; no keyring item left behind |
| `./install.sh --skip-tests` after that build, then `--reinstall` from updated source | Installed build 2; `--version` reports build 2 |
| Launch under Xvfb, keyring available | Import screen shown; Diagnostics reports build 2 |
| Launch under Xvfb, session bus without a Secret Service provider | Import screen shows "The desktop keyring is not available" with the D-Bus error; nothing stored |
| Data directory modes after launch | `ambulando/` and `ambulando/identity/` are 0700 |

Build 2 graphical check (2026-12-17) in an isolated Ubuntu 24.04.5 arm64 VM with a sway (Wayland) session, the app running through XWayland. This is not Omarchy, and not Ubuntu's default GNOME session:

| Check | Result |
| --- | --- |
| `git clone` of public `main` and `./install.sh` (tests included) | Passed in 65 s: core 28, integration 25 (3 live keyring tests skipped), desktop 11; build 1 kept for rollback |
| Import a throwaway key with real keyboard events (F6 to the form, Tab between fields) into a throwaway gnome-keyring | Imported; two keyring items created; the key was not found anywhere in the data directory; data and identity directories 0700 |
| Sign in to a live NStack (descriptor check and signed workspace discovery only; no messages) | "You're connected … but your account isn't in any workspace yet", with the account ID |
| Restart | Opened unlocked, without the PIN |
| Ctrl+Shift+L, then restart | Session key removed from the keyring; the next start asked for the PIN, which unlocked it |
| Cleanup | Keyring items, identity data and the throwaway keyring removed; VM stopped |

Not covered: reading or sending chat on a live server (no test channel was designated), the keyring unlock prompt of a login session, and GPU rendering (the VM has no 3D device; Skia used its software fallback).

Arch's `jdk21-openjdk` (jmods, `jlink`) and the pacman dependency command have not been exercised: Docker Hub was unreachable from the development machine, so no Arch container ran. They are the first things to check on an Omarchy target.

Results for build 4 (M1C local integration, 2026-12-17), in a disposable Ubuntu 24.04.5 arm64 container (verified Ubuntu base, no host mounts). A container is not a desktop session:

| Check | Result |
| --- | --- |
| Clean `./gradlew build` | Passed: core 83, integration 48 (8 live tests skipped), desktop 14 |
| `./install.sh --skip-tests`, then `--reinstall` twice after source changes | Installed build 4 with `libexec/artefact-host/artefact-host.py` (0644). The first reinstall exposed a build 1–3 bug: rebuilding an existing app image failed on jlink's read-only legal files, which would also have broken `update.sh`; `linuxAppImage` now starts from an empty image, and repeated rebuilds pass |
| `--install-deps --dry-run` | Lists the viewer packages for Ubuntu |
| `tests/artefact-host-live.sh` with the installed helper, Xvfb (X11) and headless sway (Wayland) | X11 5 of 5 (real XTEST pointer and key input reached the artefact), Wayland 4 of 4 (input skipped: no input devices). No request from the viewer reached the loopback sentinel; the unprotected control did |
| Installed app under headless sway | Started (XWayland), build 4 shown; the viewer check reported ready under sway; closing it left no viewer or web process |

Not covered: Omarchy, a real Ubuntu desktop, the OpenURI portal on a desktop, HiDPI, and the pacman dependency line.
