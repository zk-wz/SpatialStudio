#!/usr/bin/env bash
set -euo pipefail
exec python3 environment-patches/wine-261202-1/build.py "$@"
