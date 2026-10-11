#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
if [[ "${2:-}" == "--import-runtime" ]]; then
  [[ $# == 3 ]]
  exec python3 "$app_dir/import-runtime.py" "$1" --archive "$3"
fi
exec python3 "$app_dir/../tools/build_app.py" chromium "$@"
