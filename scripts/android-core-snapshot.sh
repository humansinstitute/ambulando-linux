#!/bin/sh
# Materialises the pinned Android `core` snapshot that the Gradle build includes.
#
# Reads gradle/android-core.properties and extracts, at exactly that commit, the
# paths Android `core` needs to compile and test into
# build/android-core/<commit>/ (ignored by Git). It never writes into an Android
# checkout: `git archive` only reads it.
#
# Source of the commit, in order:
#   1. AMBULANDO_ANDROID_REPO, a local Android checkout that contains the commit;
#   2. a shallow fetch of that single commit from android.core.repository.
#
# Prints the snapshot directory on success. Safe to run repeatedly: a complete
# snapshot is reused.
set -eu

root=$(cd "$(dirname "$0")/.." && pwd -P)
props="$root/gradle/android-core.properties"

prop() { sed -n "s/^$1=//p" "$props" | tail -n 1; }
commit=$(prop android.core.commit)
repository=$(prop android.core.repository)

case "$commit" in
  *[!0-9a-f]*|'') echo "android-core-snapshot: android.core.commit must be a full lowercase SHA-1" >&2; exit 1 ;;
esac
[ ${#commit} -eq 40 ] || { echo "android-core-snapshot: android.core.commit must have 40 hex digits" >&2; exit 1; }

base="$root/build/android-core"
dest="$base/$commit"
stamp="$dest/.ambulando-snapshot"
if [ -f "$stamp" ] && [ "$(cat "$stamp")" = "$commit" ]; then
  echo "$dest"
  exit 0
fi

# Paths Android `core` reads to build and run its own tests at the pin.
paths="core test-fixtures gradle/libs.versions.toml tools/app-schema-baselines scripts/chief-of-staff/fixtures app/src/main/kotlin"

mkdir -p "$base"
work=$(mktemp -d "$base/.tmp.XXXXXX")
trap 'rm -rf "$work"' EXIT INT TERM

if [ -n "${AMBULANDO_ANDROID_REPO:-}" ] && git -C "$AMBULANDO_ANDROID_REPO" cat-file -e "$commit^{commit}" 2>/dev/null; then
  source_repo="$AMBULANDO_ANDROID_REPO"
else
  git init -q --bare "$work/fetch.git"
  echo "android-core-snapshot: fetching $commit from $repository" >&2
  git -C "$work/fetch.git" fetch -q --depth 1 "$repository" "$commit"
  source_repo="$work/fetch.git"
fi

actual=$(git -C "$source_repo" rev-parse "$commit^{commit}")
[ "$actual" = "$commit" ] || { echo "android-core-snapshot: resolved $actual, expected $commit" >&2; exit 1; }

mkdir "$work/tree"
# shellcheck disable=SC2086 # the path list is intentionally split into words
git -C "$source_repo" archive --format=tar "$commit" $paths | tar -x -C "$work/tree"
printf '%s' "$commit" > "$work/tree/.ambulando-snapshot"

rm -rf "$dest"
mv "$work/tree" "$dest"
echo "$dest"
