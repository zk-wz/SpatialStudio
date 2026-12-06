#!/usr/bin/env bash
set -euo pipefail
exec python3 environment-patches/wine-261202-2/build.py "$@"
