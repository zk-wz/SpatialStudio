#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
if [[ $# == 3 && "$2" == --reuse-publish ]]; then
  python3 "$app_dir/compile.py" "$1" --reuse-publish "$3"
  set -- "$1"
fi
exec python3 "$app_dir/../tools/build_app.py" osu "$@"
