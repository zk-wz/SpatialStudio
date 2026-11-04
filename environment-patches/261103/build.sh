#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
install -Dm644 environment-patches/261103/protect.py environment-patches/261103/workspace/output/payload/protect.py
install -Dm644 environment-patches/261103/protected-packages.json environment-patches/261103/workspace/output/payload/protected-packages.json
exec python3 scripts/initial-software/prepare.py --build-only --version 261103 "$@"
