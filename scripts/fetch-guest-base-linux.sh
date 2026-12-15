#!/usr/bin/env bash
set -euo pipefail
exec bash "$(dirname "$0")/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
