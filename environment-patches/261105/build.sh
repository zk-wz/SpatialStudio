#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
exec python3 scripts/initial-software/build-combined.py --version 261105 "$@"
