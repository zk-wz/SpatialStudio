#!/usr/bin/env bash
set -euo pipefail
exec bash "$(dirname "$0")/run-arch-linux.sh" scripts/guest-base/test-package-pages-in-wsl.sh
