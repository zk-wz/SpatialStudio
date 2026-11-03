#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/lib/linux-common.sh"
bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
exec bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
