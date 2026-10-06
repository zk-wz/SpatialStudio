#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../../.." && pwd)"
exec python3 "$root/AppCenterServer/apps/tools/build_app.py" moonlight "${1:?配方版本必填}"
