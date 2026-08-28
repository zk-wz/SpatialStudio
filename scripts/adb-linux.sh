#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB_PORT="${SPATIAL_ADB_SERVER_PORT:-5037}"
ADB_HOST="${SPATIAL_ADB_SERVER_HOST:-}"
ADB_BIN="$REPO_DIR/tools/android-sdk/platform-tools/adb"
WINDOWS_ADB="${SPATIAL_WINDOWS_ADB:-/mnt/c/Tools/platform-tools/adb.exe}"

if [[ ! -x "$ADB_BIN" ]]; then
  printf '%s\n' 'Linux adb 不存在；请先运行 scripts/bootstrap-linux.sh。' >&2
  exit 1
fi

if [[ ! "$ADB_PORT" =~ ^[0-9]+$ ]] || ((ADB_PORT < 1 || ADB_PORT > 65535)); then
  printf '无效的 ADB server 端口：%s\n' "$ADB_PORT" >&2
  exit 2
fi

if [[ -z "$ADB_HOST" ]]; then
  IP_BIN="$(command -v ip || true)"
  if [[ -z "$IP_BIN" ]]; then
    printf '%s\n' '找不到 ip；无法解析 WSL NAT 的 Windows host 地址。' >&2
    exit 1
  fi
  while read -r destination route_kind gateway _; do
    if [[ "$destination" == default && "$route_kind" == via && -n "$gateway" ]]; then
      ADB_HOST="$gateway"
      break
    fi
  done < <("$IP_BIN" -4 route show default)
fi

if [[ -z "$ADB_HOST" ]]; then
  printf '%s\n' \
    '无法从默认路由解析 Windows host；可设置 SPATIAL_ADB_SERVER_HOST 显式指定。' >&2
  exit 1
fi

TIMEOUT_BIN="$(command -v timeout || true)"
if [[ -z "$TIMEOUT_BIN" ]]; then
  printf '%s\n' '找不到 timeout；无法对 ADB server 连接执行有界探测。' >&2
  exit 1
fi

server_reachable() {
  "$TIMEOUT_BIN" 0.5 "$BASH" -c \
    'exec 3<>"/dev/tcp/$1/$2"' spatial-adb-probe "$ADB_HOST" "$ADB_PORT" \
    2>/dev/null
}

wait_for_server() {
  local attempt
  for ((attempt = 0; attempt < 30; attempt++)); do
    if server_reachable; then
      return 0
    fi
    sleep 0.1
  done
  return 1
}

# NAT 下 Windows localhost 不会映射到 WSL。Windows adb 持有 USB，项目内 Linux adb
# 只作 client，并通过默认网关对应的 Windows host 地址访问 smart socket。
if ! server_reachable; then
  if [[ "$ADB_PORT" == 5037 && -x "$WINDOWS_ADB" ]]; then
    "$WINDOWS_ADB" -a start-server >/dev/null
    if ! wait_for_server; then
      # 普通 start-server 不会改变一个已存在的 loopback-only server；只在该 server
      # 对当前 WSL 不可达时重启为 NAT 可达监听。
      "$WINDOWS_ADB" kill-server >/dev/null 2>&1 || true
      "$WINDOWS_ADB" -a start-server >/dev/null
      wait_for_server || true
    fi
  fi
fi

if ! server_reachable; then
  printf 'ADB server 不可达：%s:%s。\n' "$ADB_HOST" "$ADB_PORT" >&2
  if [[ "$ADB_PORT" == 5037 ]]; then
    printf '%s\n' \
      '请确认 C:/Tools/platform-tools/adb.exe 存在，并允许 Windows/Hyper-V 防火墙接收入站 TCP 5037。' >&2
  else
    printf '%s\n' '请先在该 Windows host/port 启动可达的 ADB server。' >&2
  fi
  exit 1
fi

exec "$ADB_BIN" -H "$ADB_HOST" -P "$ADB_PORT" "$@"
