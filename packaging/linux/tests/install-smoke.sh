#!/usr/bin/env bash
# Isolated checks for install.sh and update.sh. Everything happens under a new
# temporary directory that is removed afterwards; nothing touches the user's
# real XDG directories. A stub app image stands in for the Compose build, so
# this tests the install logic, not the application.
#
# Usage: packaging/linux/tests/install-smoke.sh

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
work="$(mktemp -d "${TMPDIR:-/tmp}/ambulando-install-smoke.XXXXXX")"
work="$(cd "$work" && pwd -P)"
trap 'rm -rf "$work"' EXIT
export AMBULANDO_ALLOW_NON_LINUX=1
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1

passed=0
pass() { passed=$((passed + 1)); printf 'ok %d - %s\n' "$passed" "$1"; }
fail() { printf 'not ok - %s\n' "$1" >&2; exit 1; }
expect() { local what="$1"; shift; if "$@"; then pass "$what"; else fail "$what"; fi; }
expect_failure() { local what="$1"; shift; if "$@" >"$work/last.log" 2>&1; then fail "$what (unexpectedly succeeded)"; else pass "$what"; fi; }

# A minimal copy of the repository: the scripts, templates, icons and version source.
make_checkout() {
  local dir="$1"
  mkdir -p "$dir/packaging/linux"
  cp -R "$repo_root/packaging/linux/install.sh" "$repo_root/packaging/linux/update.sh" \
    "$repo_root/packaging/linux/ambulando.desktop.in" "$repo_root/packaging/linux/icons" "$dir/packaging/linux/"
  cp "$repo_root/gradle.properties" "$dir/"
}

set_build() { sed -i.bak "s/^ambulando.build=.*/ambulando.build=$2/" "$1/gradle.properties" && rm -f "$1/gradle.properties.bak"; }

stub="$work/stub-image"
mkdir -p "$stub/bin" "$stub/lib"
cat >"$stub/bin/ambulando" <<'EOF'
#!/usr/bin/env bash
printf 'stub args=%s nonreparenting=%s\n' "$*" "${_JAVA_AWT_WM_NONREPARENTING:-unset}"
EOF
chmod 755 "$stub/bin/ambulando"

checkout="$work/checkout"
make_checkout "$checkout"
prefix="$work/prefix"
install() { "$checkout/packaging/linux/install.sh" --prefix "$prefix" --app-image "$stub" "$@"; }
active_build() { sed -n 's/^build=//p' "$prefix/share/ambulando/current/INSTALL_INFO"; }
version="$(sed -n 's/^ambulando.version=//p' "$checkout/gradle.properties")"

# Dry run changes nothing.
set_build "$checkout" 10
install --dry-run >"$work/dry.log"
expect "dry run creates no install" test ! -e "$prefix/share/ambulando"

# First install.
install >"$work/install.log"
expect "current points at the new version" test "$(readlink "$prefix/share/ambulando/current")" = "versions/$version-10"
expect "install info records the build" test "$(active_build)" = 10
expect "launcher is executable" test -x "$prefix/bin/ambulando"
expect "launcher runs the active version with the tiling-WM setting" \
  test "$("$prefix/bin/ambulando" --flag)" = "stub args=--flag nonreparenting=1"
desktop="$prefix/share/applications/studio.otherstuff.ambulando.desktop"
expect "desktop entry launches the launcher" grep -qx "Exec=$prefix/bin/ambulando" "$desktop"
expect "desktop entry window class matches the app" grep -qx "StartupWMClass=ambulando" "$desktop"
expect "desktop entry has no template markers" bash -c "! grep -q '@' '$desktop'"
expect "icons installed" test -f "$prefix/share/icons/hicolor/512x512/apps/studio.otherstuff.ambulando.png"
expect "no staging directories remain" bash -c "! ls -A '$prefix/share/ambulando/versions' | grep -q '^\.'"

# Same build again.
expect_failure "same build is refused without --reinstall" install
install --reinstall >/dev/null
expect "reinstall keeps the same active build" test "$(active_build)" = 10

# Upgrades keep one previous version.
set_build "$checkout" 11
install >/dev/null
expect "upgrade switches to build 11" test "$(active_build)" = 11
expect "previous version kept for rollback" test -d "$prefix/share/ambulando/versions/$version-10"
set_build "$checkout" 12
install >/dev/null
expect "upgrade switches to build 12" test "$(active_build)" = 12
expect "only the active and previous versions remain" \
  test "$(ls "$prefix/share/ambulando/versions" | tr '\n' ' ')" = "$version-11 $version-12 "

# Downgrade.
set_build "$checkout" 9
expect_failure "older build is refused" install
expect "refused downgrade leaves build 12 active" test "$(active_build)" = 12

# Invalid version source.
set_build "$checkout" abc
expect_failure "non-numeric build number is refused" install

# update.sh: fast-forward only.
origin="$work/origin.git"
source_repo="$work/source"
target_repo="$work/target"
make_checkout "$source_repo"
set_build "$source_repo" 20
git -C "$source_repo" init -q -b main
git -C "$source_repo" -c user.name=t -c user.email=t@example.invalid add -A
git -C "$source_repo" -c user.name=t -c user.email=t@example.invalid commit -q -m "build 20"
git clone -q --bare "$source_repo" "$origin"
git clone -q "$origin" "$target_repo"
update() { "$target_repo/packaging/linux/update.sh" --prefix "$prefix" --app-image "$stub" "$@"; }

update >"$work/update.log"
expect "update installs the checkout's build" test "$(active_build)" = 20

git -C "$source_repo" remote add origin "$origin"
set_build "$source_repo" 21
git -C "$source_repo" -c user.name=t -c user.email=t@example.invalid commit -q -am "build 21"
git -C "$source_repo" push -q origin main
update >>"$work/update.log"
expect "update fast-forwards and installs build 21" test "$(active_build)" = 21
expect "update reached the remote commit" test "$(git -C "$target_repo" rev-parse HEAD)" = "$(git -C "$source_repo" rev-parse HEAD)"

printf 'local change\n' >>"$target_repo/gradle.properties"
expect_failure "update refuses uncommitted tracked changes" update
git -C "$target_repo" checkout -q -- gradle.properties

git -C "$target_repo" -c user.name=t -c user.email=t@example.invalid commit -q --allow-empty -m "local only"
set_build "$source_repo" 22
git -C "$source_repo" -c user.name=t -c user.email=t@example.invalid commit -q -am "build 22"
git -C "$source_repo" push -q origin main
expect_failure "update refuses a diverged branch" update
expect "diverged update leaves build 21 active" test "$(active_build)" = 21

printf '%d checks passed\n' "$passed"
