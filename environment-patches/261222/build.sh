#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
install -Dm644 environment-patches/261222/steps.py environment-patches/261222/workspace/output/payload/steps.py
exec python3 scripts/initial-software/prepare.py --build-only --version 261222 "$@"
