#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/../lib/linux-common.sh"
exec python3 "$REPO_ROOT/scripts/guest-audio/prepare.py"
