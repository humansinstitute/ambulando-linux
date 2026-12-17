#!/usr/bin/env bash
# Fast-forwards this checkout and reinstalls Ambulando. See packaging/linux/update.sh --help.
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/packaging/linux/update.sh" "$@"
