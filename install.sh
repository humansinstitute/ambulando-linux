#!/usr/bin/env bash
# Builds and installs Ambulando for the current user. See packaging/linux/install.sh --help.
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/packaging/linux/install.sh" "$@"
