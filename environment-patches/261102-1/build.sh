#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
exec python3 scripts/initial-software/prepare.py --build-only --version 261102-1 "$@"
