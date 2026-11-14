#!/usr/bin/env bash
set -euo pipefail
exec python3 environment-patches/wine-261112-3/build.py "$@"
