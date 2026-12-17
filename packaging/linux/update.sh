#!/usr/bin/env bash
# Updates this checkout from its remote and installs the new build.
# It only fast-forwards: local commits, uncommitted changes to tracked files or
# a diverged branch stop the update rather than being overwritten.
#
# Usage: packaging/linux/update.sh [install.sh options]
#   Every option is passed to install.sh (for example --install-deps).

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"

die() { printf 'error: %s\n' "$*" >&2; exit 1; }

case "${1:-}" in
  -h|--help) sed -n '2,/^$/s/^# \{0,1\}//p' "${BASH_SOURCE[0]}"; exit 0 ;;
esac

git -C "$repo_root" rev-parse --is-inside-work-tree >/dev/null 2>&1 || die "$repo_root is not a Git checkout"

branch="$(git -C "$repo_root" symbolic-ref --quiet --short HEAD)" || die "the checkout is not on a branch"
upstream="$(git -C "$repo_root" rev-parse --abbrev-ref --symbolic-full-name '@{upstream}' 2>/dev/null)" \
  || die "branch $branch has no upstream to update from"

if [[ -n "$(git -C "$repo_root" status --porcelain --untracked-files=no)" ]]; then
  die "tracked files have local changes; commit or stash them first"
fi

before="$(git -C "$repo_root" rev-parse HEAD)"
remote="${upstream%%/*}"
printf 'Fetching %s from %s\n' "$upstream" "$remote"
git -C "$repo_root" fetch --quiet "$remote"

if ! git -C "$repo_root" merge-base --is-ancestor HEAD "$upstream"; then
  die "$branch has commits that are not on $upstream; refusing to update"
fi
git -C "$repo_root" merge --ff-only --quiet "$upstream"
after="$(git -C "$repo_root" rev-parse HEAD)"

if [[ "$before" == "$after" ]]; then
  printf 'Already up to date at %s.\n' "$(git -C "$repo_root" rev-parse --short=12 HEAD)"
else
  printf 'Updated %s to %s.\n' "$(git -C "$repo_root" rev-parse --short=12 "$before")" "$(git -C "$repo_root" rev-parse --short=12 HEAD)"
fi

exec "$script_dir/install.sh" "$@"
