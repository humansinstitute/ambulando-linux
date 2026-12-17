#!/usr/bin/env bash
# Builds Ambulando from this checkout on the Linux machine that will run it,
# then installs it for the current user. Omarchy is the first supported target,
# Ubuntu the second. Safe to run again: each build installs side by side, the
# active version switches atomically and the previous version is kept for
# rollback. Nothing is installed system-wide and sudo is used only with
# --install-deps.
#
# Usage: packaging/linux/install.sh [options]
#   --install-deps    install build and runtime dependencies with the distribution's
#                     package manager (asks for sudo; shows the command first)
#   --skip-tests      build without running the automated tests
#   --reinstall       allow installing the build number that is already active
#   --prefix DIR      install under DIR (DIR/share, DIR/bin) instead of the XDG
#                     user locations; used for isolated test installs
#   --app-image DIR   install an already built app image instead of building
#                     (DIR must contain bin/ambulando); used for tests
#   --dry-run         print what would happen and change nothing
#   -h, --help        show this help
#
# Environment: JAVA_HOME selects the JDK 21 used for the build.
# AMBULANDO_ALLOW_NON_LINUX=1 lets the install steps run on a non-Linux
# development machine together with --app-image (tests only).

set -euo pipefail
umask 022

readonly APP_ID="studio.otherstuff.ambulando"
readonly APP_NAME="ambulando"

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"

install_deps=false
run_tests=true
reinstall=false
prefix=""
app_image=""
dry_run=false
jdk=""

say() { printf '%s\n' "$*"; }
warn() { printf 'warning: %s\n' "$*" >&2; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }
run() {
  if $dry_run; then say "would run: $*"; else "$@"; fi
}

usage() { sed -n '2,/^$/s/^# \{0,1\}//p' "${BASH_SOURCE[0]}"; }

while (($#)); do
  case "$1" in
    --install-deps) install_deps=true ;;
    --skip-tests) run_tests=false ;;
    --reinstall) reinstall=true ;;
    --prefix) shift; [[ $# -gt 0 ]] || die "--prefix needs a directory"; prefix="$1" ;;
    --app-image) shift; [[ $# -gt 0 ]] || die "--app-image needs a directory"; app_image="$1" ;;
    --dry-run) dry_run=true ;;
    -h|--help) usage; exit 0 ;;
    *) die "unknown option: $1 (see --help)" ;;
  esac
  shift
done

# --- Version (single source: gradle.properties) ------------------------------

property() {
  local value
  value="$(sed -n "s/^$1=//p" "$repo_root/gradle.properties" | tail -n 1 | tr -d '[:space:]')"
  [[ -n "$value" ]] || die "gradle.properties has no $1"
  printf '%s' "$value"
}
version="$(property ambulando.version)"
build="$(property ambulando.build)"
[[ "$build" =~ ^[0-9]+$ ]] || die "ambulando.build must be a whole number, got '$build'"
commit="$(git -C "$repo_root" rev-parse --short=12 HEAD 2>/dev/null || printf unknown)"

# --- Target detection ----------------------------------------------------------

os_id=""; os_like=""; os_name=""
if [[ -r /etc/os-release ]]; then
  # shellcheck disable=SC1091
  os_id="$(. /etc/os-release && printf '%s' "${ID:-}")"
  os_like="$(. /etc/os-release && printf '%s' "${ID_LIKE:-}")"
  os_name="$(. /etc/os-release && printf '%s' "${PRETTY_NAME:-${NAME:-}}")"
fi

target="unsupported"
if [[ "$(uname -s)" != "Linux" ]]; then
  target="non-linux"
elif [[ "$os_id" == "arch" || " $os_like " == *" arch "* ]]; then
  if [[ -d "${OMARCHY_PATH:-$HOME/.local/share/omarchy}" ]]; then target="omarchy"; else target="arch"; fi
elif [[ "$os_id" == "ubuntu" ]]; then
  target="ubuntu"
fi

case "$target" in
  omarchy) say "Target: Omarchy ($os_name), the first supported target." ;;
  ubuntu) say "Target: Ubuntu ($os_name), the second supported target." ;;
  arch) warn "Arch Linux without Omarchy is not a supported target; continuing with the Omarchy build steps." ;;
  non-linux)
    [[ "${AMBULANDO_ALLOW_NON_LINUX:-}" == "1" && -n "$app_image" ]] \
      || die "Ambulando Linux installs only on Linux (Omarchy first, Ubuntu second)."
    warn "Not Linux: running install steps for testing only." ;;
  *) warn "${os_name:-This distribution} is not a supported target (Omarchy, Ubuntu); continuing without guarantees." ;;
esac

# --- Build dependencies ------------------------------------------------------

deps_command() {
  case "$target" in
    omarchy|arch) printf 'sudo pacman -S --needed jdk21-openjdk git libglvnd fontconfig libsecret gnome-keyring webkitgtk-6.0 python-gobject bubblewrap xdg-dbus-proxy' ;;
    ubuntu) printf 'sudo apt-get update && sudo apt-get install -y openjdk-21-jdk git libegl1 libgl1 fontconfig libsecret-tools gnome-keyring gir1.2-webkit-6.0 gir1.2-gtk-4.0 python3-gi bubblewrap xdg-dbus-proxy' ;;
    *) printf '' ;;
  esac
}

java_major() {
  "$1/bin/java" -XshowSettings:properties -version 2>&1 \
    | sed -n 's/^ *java\.specification\.version = //p' | head -n 1
}

# A usable JDK is version 21 with jlink and the jmods directory: the build links
# a private Java runtime from the jmods into the app image.
usable_jdk() {
  [[ -x "$1/bin/java" && -x "$1/bin/jlink" && -d "$1/jmods" && "$(java_major "$1")" == "21" ]]
}

find_jdk() {
  local candidate
  for candidate in "${JAVA_HOME:-}" /usr/lib/jvm/java-21-openjdk /usr/lib/jvm/java-21-openjdk-*; do
    [[ -n "$candidate" ]] || continue
    if usable_jdk "$candidate"; then printf '%s' "$candidate"; return 0; fi
  done
  return 1
}

if [[ -z "$app_image" ]]; then
  command_text="$(deps_command)"
  if $install_deps; then
    [[ -n "$command_text" ]] || die "--install-deps knows only Omarchy, Arch and Ubuntu; install JDK 21, git, EGL/GL and fontconfig yourself."
    say "Installing dependencies: $command_text"
    run bash -c "$command_text"
  fi
  if ! jdk="$(find_jdk)" || ! command -v git >/dev/null 2>&1; then
    if $dry_run && $install_deps; then
      jdk=""
    else
      [[ -n "$command_text" ]] && say "Install the dependencies with: $command_text (or rerun with --install-deps)"
      die "JDK 21 (with jlink and jmods) and git are required to build. Set JAVA_HOME to a JDK 21 if it is installed elsewhere."
    fi
  fi
  say "Using JDK: ${jdk:-<to be installed>}"
fi

# --- Runtime libraries ---------------------------------------------------------
# The Compose renderer (Skiko) loads libEGL and libGL, and text needs fontconfig.
# Desktop installs normally have them; report any that are missing.
if [[ "$target" != "non-linux" ]] && command -v ldconfig >/dev/null 2>&1; then
  missing=()
  for library in libEGL.so.1 libGL.so.1 libfontconfig.so.1; do
    ldconfig -p 2>/dev/null | grep -q "$library" || missing+=("$library")
  done
  if ((${#missing[@]})); then
    warn "missing runtime libraries: ${missing[*]}. The app will not start without them; install them with: $(deps_command)"
  fi
  # Identity storage uses the Secret Service through libsecret's client. Without it
  # the app starts but refuses to store an identity (it never falls back to a file).
  if ! command -v secret-tool >/dev/null 2>&1; then
    warn "secret-tool (libsecret) is not installed: Ambulando cannot keep your identity until it is. Install it with: $(deps_command)"
  fi
  # HTML artefacts open only in the sandboxed viewer (system Python 3 with PyGObject, WebKitGTK 6.0, GTK 4,
  # bubblewrap). Without them the app runs and says artefacts cannot be opened; it never shows them unsandboxed.
  if ! command -v bwrap >/dev/null 2>&1 || ! /usr/bin/python3 -I -c 'import gi; gi.require_version("Gtk", "4.0"); gi.require_version("WebKit", "6.0")' >/dev/null 2>&1; then
    warn "the artefact viewer's packages (WebKitGTK 6.0 for Python, GTK 4, bubblewrap) are missing: HTML artefacts will not open. Install them with: $(deps_command)"
  fi
fi

# --- Install locations --------------------------------------------------------

if [[ -n "$prefix" ]]; then
  mkdir -p "$prefix"
  prefix="$(cd "$prefix" && pwd)"
  data_home="$prefix/share"
  bin_dir="$prefix/bin"
else
  data_home="${XDG_DATA_HOME:-}"
  [[ "$data_home" == /* ]] || data_home="$HOME/.local/share"
  bin_dir="$HOME/.local/bin"
fi
app_root="$data_home/$APP_NAME"
versions_dir="$app_root/versions"
current_link="$app_root/current"
launcher="$bin_dir/$APP_NAME"
desktop_file="$data_home/applications/$APP_ID.desktop"
icon_dir="$data_home/icons/hicolor"
release="$version-$build"

installed_build() {
  local info="$current_link/INSTALL_INFO"
  [[ -r "$info" ]] && sed -n 's/^build=//p' "$info" | head -n 1
}

active="$(installed_build || true)"
if [[ -n "$active" ]]; then
  if ((build < active)); then
    die "build $build is older than the installed build $active; refusing to downgrade. Switch the active version with the 'current' link in $app_root if you need to roll back."
  elif ((build == active)) && ! $reinstall; then
    die "build $build is already installed. Raise ambulando.build in gradle.properties for a new build, or pass --reinstall."
  fi
fi

say "Installing Ambulando $version (build $build, source $commit) into $app_root"

# --- Build ----------------------------------------------------------------------

if [[ -z "$app_image" ]]; then
  tasks=(:desktop:linuxAppImage)
  $run_tests && tasks=(test "${tasks[@]}")
  run env JAVA_HOME="$jdk" "$repo_root/gradlew" --project-dir "$repo_root" --no-daemon --console=plain "${tasks[@]}"
  app_image="$repo_root/desktop/build/linux-app/$APP_NAME"
fi

if ! $dry_run; then
  [[ -x "$app_image/bin/$APP_NAME" ]] || die "app image at $app_image has no bin/$APP_NAME"
fi

# --- Install side by side, then switch -----------------------------------------

atomic_link() {
  # Replace link $2 with a link to $1 in one rename, so a running launcher never sees no link.
  local tmp="$2.new.$$"
  ln -s "$1" "$tmp"
  if mv -T "$tmp" "$2" 2>/dev/null; then return 0; fi
  # BSD mv (development machines) has no -T; rename(2) still replaces the link.
  mv -f -h "$tmp" "$2" 2>/dev/null || { rm -f "$2"; mv "$tmp" "$2"; }
}

write_install() {
  local staging="$versions_dir/.staging-$release.$$"
  local destination="$versions_dir/$release"
  mkdir -p "$versions_dir"
  rm -rf "$staging"
  cp -R "$app_image" "$staging"
  cat >"$staging/INSTALL_INFO" <<EOF
version=$version
build=$build
commit=$commit
target=$target
installed=$(date -u +%Y-%m-%dT%H:%M:%SZ)
EOF
  # Verify the copy before it can become active.
  [[ -x "$staging/bin/$APP_NAME" ]] || { rm -rf "$staging"; die "staged copy is incomplete"; }
  [[ -f "$staging/libexec/artefact-host/artefact-host.py" ]] || warn "this app image has no artefact viewer; HTML artefacts will not open"
  if [[ -d "$destination" ]]; then
    # Reinstalling the same build: move the old copy aside before replacing it.
    local aside="$versions_dir/.replaced-$release.$$"
    mv "$destination" "$aside"
    mv "$staging" "$destination"
    atomic_link "versions/$release" "$current_link"
    rm -rf "$aside"
  else
    mv "$staging" "$destination"
    atomic_link "versions/$release" "$current_link"
  fi
}

write_launcher() {
  mkdir -p "$bin_dir"
  local tmp="$launcher.new.$$"
  cat >"$tmp" <<EOF
#!/usr/bin/env bash
# Ambulando launcher written by install.sh. It runs the active version.
set -euo pipefail
# Tiling window managers (Hyprland on Omarchy) do not reparent windows; Java's
# X11 toolkit needs to know, or windows can stay blank under XWayland.
export _JAVA_AWT_WM_NONREPARENTING=1
exec "$current_link/bin/$APP_NAME" "\$@"
EOF
  chmod 755 "$tmp"
  mv -f "$tmp" "$launcher"
}

write_desktop_entry() {
  mkdir -p "$(dirname "$desktop_file")" "$icon_dir/256x256/apps" "$icon_dir/512x512/apps"
  cp "$repo_root/packaging/linux/icons/ambulando-256.png" "$icon_dir/256x256/apps/$APP_ID.png"
  cp "$repo_root/packaging/linux/icons/ambulando-512.png" "$icon_dir/512x512/apps/$APP_ID.png"
  local tmp="$desktop_file.new.$$"
  sed -e "s|@LAUNCHER@|$launcher|g" -e "s|@APP_ID@|$APP_ID|g" \
    "$repo_root/packaging/linux/ambulando.desktop.in" >"$tmp"
  mv -f "$tmp" "$desktop_file"
  if command -v desktop-file-validate >/dev/null 2>&1; then
    desktop-file-validate "$desktop_file" || warn "desktop-file-validate reported problems in $desktop_file"
  fi
  if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database "$(dirname "$desktop_file")" >/dev/null 2>&1 || true
  fi
  if command -v gtk-update-icon-cache >/dev/null 2>&1 && [[ -f "$icon_dir/index.theme" ]]; then
    gtk-update-icon-cache -q -t "$icon_dir" >/dev/null 2>&1 || true
  fi
}

prune_versions() {
  # Keep the active version and the one before it; remove older ones.
  local keep_active keep_previous entry name
  keep_active="$(basename "$(readlink "$current_link")")"
  keep_previous="$1"
  for entry in "$versions_dir"/*; do
    [[ -d "$entry" ]] || continue
    name="$(basename "$entry")"
    [[ "$name" == "$keep_active" || "$name" == "$keep_previous" ]] && continue
    rm -rf -- "${versions_dir:?}/$name"
    say "Removed old version $name"
  done
}

if $dry_run; then
  say "would install app image $app_image as $versions_dir/$release"
  say "would point $current_link at versions/$release"
  say "would write $launcher and $desktop_file"
  exit 0
fi

previous=""
[[ -L "$current_link" ]] && previous="$(basename "$(readlink "$current_link")")"
write_install
write_launcher
write_desktop_entry
prune_versions "$previous"

say "Installed Ambulando $version (build $build)."
say "  Launcher:      $launcher"
say "  Desktop entry: $desktop_file"
[[ -n "$previous" && "$previous" != "$release" ]] && say "  Previous version kept for rollback: $previous"
case ":$PATH:" in
  *":$bin_dir:"*) ;;
  *) warn "$bin_dir is not on PATH; start Ambulando from the app launcher or run $launcher" ;;
esac
