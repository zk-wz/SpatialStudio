#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB_PORT="${SPATIAL_ADB_SERVER_PORT:-5037}"
ADB_BIN="$REPO_DIR/tools/android-sdk/platform-tools/adb"

if [[ ! -x "$ADB_BIN" ]]; then
  printf '%s\n' 'Linux adb 不存在；请先运行 scripts/bootstrap-linux.sh。' >&2
  exit 1
fi

# PICO USB 未直通 WSL 时，只在端口没有 daemon 的情况下从 WSL 启动 USB 传输桥。
# 后续命令始终由 Linux adb 客户端执行。
if ! (exec 3<>"/dev/tcp/127.0.0.1/$ADB_PORT") 2>/dev/null; then
  BRIDGE='/mnt/c/Tools/platform-tools/adb.exe'
  if [[ "$ADB_PORT" == 5037 && -x "$BRIDGE" ]]; then
    "$BRIDGE" start-server >/dev/null
  fi
fi

exec "$ADB_BIN" -P "$ADB_PORT" "$@"
