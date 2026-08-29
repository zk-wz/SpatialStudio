#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

usage() {
    cat <<'EOF'
用法：
  ./scripts/open-media-player-linux.sh <app-files-relative-media-path> [title]

通过 Debug APK 的显式 RuntimeProbeService 打开 SpatialStudio 媒体播放器，并等待
匹配 mediaId 的真实 PLAYING 事件。不会发送 manifest broadcast。
EOF
}

[[ $# -ge 1 && $# -le 2 ]] || { usage >&2; exit 64; }
[[ "${1:-}" != "-h" && "${1:-}" != "--help" ]] || { usage; exit 0; }

args=(
    "$1"
)
if [[ $# -eq 2 ]]; then
    args+=("$2")
fi
exec python3 "$SCRIPT_DIR/open_media_player.py" "${args[@]}"
