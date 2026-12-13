#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
exec python3 "$app_dir/../tools/build_app.py" spatialstudio-translation "$@"
