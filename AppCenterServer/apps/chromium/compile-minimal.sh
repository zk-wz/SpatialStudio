#!/usr/bin/env bash
# 固定源码/DEPS在应用workspace内生成完整Linux ARM64 Chromium。
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
exec python3 "$app_dir/compile-minimal.py" "$1"
