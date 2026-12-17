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
| `--install-deps` | Installs the build and runtime dependencies after showing the command (safe to repeat; existing packages are kept). Omarchy and Arch: `pacman -S --needed jdk21-openjdk git libglvnd fontconfig`. Ubuntu: `apt-get install openjdk-21-jdk git libegl1 libgl1 fontconfig`. |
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
| `~/.local/bin/ambulando` | Launcher that runs the active version |
| `$XDG_DATA_HOME/applications/studio.otherstuff.ambulando.desktop` | App menu entry (Omarchy's launcher and GNOME both read it) |
| `$XDG_DATA_HOME/icons/hicolor/{256x256,512x512}/apps/studio.otherstuff.ambulando.png` | Icon |

`$XDG_DATA_HOME` defaults to `~/.local/share`. Nothing is written outside the user's home directory except by `--install-deps`. The app keeps its own settings in `$XDG_CONFIG_HOME/ambulando`; reinstalling and updating leave them alone.

## Safety rules the scripts follow

- **Version source:** `gradle.properties` (`ambulando.version`, `ambulando.build`). A lower build than the active one is refused. The same build is refused unless `--reinstall` is passed.
- **Atomic switch:** each build is staged, checked and then moved into `versions/` before `current` changes, so a failed build leaves the previous version active.
- **Rollback:** the previous version is kept. To roll back, point `current` at it: `ln -sfn versions/<version>-<build> ~/.local/share/ambulando/current`. Older versions are removed.
- **Updates:** `update.sh` only fast-forwards. Local commits, uncommitted changes to tracked files or a diverged branch stop the update.
- **No secrets:** the scripts handle no keys or tokens.

## Runtime strategy

The app image (`:desktop:linuxAppImage`) holds the app's jars, a private Java 21 runtime that `jlink` builds from the build JDK's `jmods`, and a launcher script. The installed app does not need a system Java. The build does, which is why JDK 21 with `jmods` is a build dependency. `jpackage` is not used, because Ubuntu's OpenJDK 21 packages do not include it.

Runtime dependencies come from the desktop: an X11 display, or XWayland under Wayland, plus fontconfig and the EGL and OpenGL libraries (`libEGL.so.1`, `libGL.so.1`) that the Compose renderer loads. Software rendering works. `install.sh` warns if those libraries are missing. The launcher sets `_JAVA_AWT_WM_NONREPARENTING=1`; tiling compositors such as Hyprland need it or Java windows can stay blank. The window class is `ambulando`, for Hyprland window rules and `StartupWMClass`.

Native Wayland is not supported yet; the app runs through XWayland. The Secret Service, notifications and URL handling are not used yet (see Diagnostics in the app).

## Verification status

Results for build 1 (M1A, 2026-12-17). A container is not a desktop session: it has no compositor, GPU or portal.

| Check | Where | Result |
| --- | --- | --- |
| `tests/install-smoke.sh` (install logic with a stub app image) | macOS development machine (BSD tools) and Ubuntu 24.04 arm64 container (GNU tools) | 25 of 25 passed on both |
| Full `./install.sh` build on target | Disposable Ubuntu 24.04.5 arm64 container with the distribution's `openjdk-21-jdk` | All 41 tests passed; app image built and installed in 87 s; 105 MB installed; `--version` reports build 1; a second run refused the same build; `desktop-file-validate` passed |
| Launch under Xvfb | Same container | Window mapped with class `ambulando`. Ctrl+2, Ctrl+Shift+D, Ctrl+, and Ctrl+Shift+S worked through real keyboard events. The compact overlay appeared at 600 px. Preferences were saved. Rendering used Skia's software fallback because Xvfb has no GL. |
| Real Omarchy desktop (Hyprland, x86_64) | Not yet run | **Blocked:** no Omarchy machine in the authorised inventory |
| Real Ubuntu desktop | Not yet run | **Blocked:** no Ubuntu machine in the authorised inventory |

Arch's `jdk21-openjdk` (jmods, `jlink`) and the pacman dependency command have not been exercised: Docker Hub was unreachable from the development machine, so no Arch container ran. They are the first things to check on an Omarchy target.
