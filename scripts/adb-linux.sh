#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -n ${SPATIALSTUDIO_CONFIG_PATH:-} || -f "$REPO_DIR/spatialstudio.local.toml" ]]; then
    port=$(python3 "$REPO_DIR/scripts/lib/project_config.py" get adb.server_port)
    set -- -P "$port" "$@"
fi
exec "${ADB_PATH:-adb}" "$@"
