#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

usage() {
    cat <<'EOF'
用法：
  SERIAL=<adb-serial> ./scripts/open-media-player-linux.sh <app-files-relative-media-path> [title]

通过 Debug APK 的显式 RuntimeProbeService 打开 SpatialStudio 媒体播放器，并等待
匹配 mediaId 的真实 PLAYING 事件。不会发送 manifest broadcast。
EOF
}

[[ $# -ge 1 && $# -le 2 ]] || { usage >&2; exit 64; }
[[ "${1:-}" != "-h" && "${1:-}" != "--help" ]] || { usage; exit 0; }

SERIAL="${SERIAL:-}"
ADB_SERVER_PORT="${SPATIAL_ADB_SERVER_PORT:-0}"
TIMEOUT_SECONDS="${MEDIA_PLAYER_OPEN_TIMEOUT:-30}"

[[ -n "$SERIAL" ]] || { echo "错误：请先 export SERIAL=<adb-serial>" >&2; exit 64; }
[[ "$ADB_SERVER_PORT" =~ ^[0-9]+$ ]] || {
    echo "错误：SPATIAL_ADB_SERVER_PORT 必须是非负整数" >&2
    exit 64
}
[[ "$TIMEOUT_SECONDS" =~ ^[1-9][0-9]*$ ]] || {
    echo "错误：MEDIA_PLAYER_OPEN_TIMEOUT 必须是正整数" >&2
    exit 64
}

args=(
    --serial "$SERIAL"
    --adb-server-port "$ADB_SERVER_PORT"
    --timeout "$TIMEOUT_SECONDS"
    "$1"
)
if [[ $# -eq 2 ]]; then
    args+=("$2")
fi
exec python3 "$SCRIPT_DIR/open_media_player.py" "${args[@]}"
