#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CONFIG_READER="$REPO_DIR/scripts/lib/project_config.py"

# No device credentials, extra config file or Windows relay required for the standard workflow.
if [[ -z "${SPATIALSTUDIO_CONFIG_PATH:-}" && ! -f "$REPO_DIR/spatialstudio.local.toml" ]]; then
  if [[ -n "${ANDROID_HOME:-}" && -x "$ANDROID_HOME/platform-tools/adb" ]]; then
    exec "$ANDROID_HOME/platform-tools/adb" "$@"
  fi
  exec "$REPO_DIR/sbk" adb "$@"
fi

if adb_config_output="$(python3 "$CONFIG_READER" adb-values)"; then
  mapfile -t ADB_CONFIG <<<"$adb_config_output"
else
  exit $?
fi
if (( ${#ADB_CONFIG[@]} < 4 )); then
  printf '%s\n' '无法读取完整的 [adb] 本机配置。' >&2
  exit 78
fi
ADB_MODE="${ADB_CONFIG[0]}"
ADB_BIN="${ADB_CONFIG[1]}"
ADB_HOST="${ADB_CONFIG[2]}"
ADB_PORT="${ADB_CONFIG[3]}"
WINDOWS_ADB="${ADB_CONFIG[4]:-}"

if [[ ! -x "$ADB_BIN" ]]; then
  printf '%s\n' 'Linux adb 不存在；请先运行 scripts/bootstrap-linux.sh。' >&2
  exit 1
fi

if [[ ! "$ADB_PORT" =~ ^[0-9]+$ ]] || ((ADB_PORT < 1 || ADB_PORT > 65535)); then
  printf '无效的 ADB server 端口：%s\n' "$ADB_PORT" >&2
  exit 2
fi

if [[ "$ADB_MODE" == local ]]; then
  exec "$ADB_BIN" -P "$ADB_PORT" "$@"
fi

if [[ "$ADB_MODE" != windows ]]; then
  printf '不支持的 adb.mode：%s\n' "$ADB_MODE" >&2
  exit 78
fi

if [[ "$ADB_HOST" == auto ]]; then
  ADB_HOST=""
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
    '无法从默认路由解析 Windows host；请编辑 spatialstudio.local.toml 的 adb.server_host。' >&2
  exit 1
fi

TIMEOUT_BIN="$(command -v timeout || true)"
if [[ -z "$TIMEOUT_BIN" ]]; then
  printf '%s\n' '找不到 timeout；无法对 ADB server 连接执行有界探测。' >&2
  exit 1
fi

server_reachable() {
  "$TIMEOUT_BIN" 0.2 "$BASH" -c \
    'exec 3<>"/dev/tcp/$1/$2"' spatial-adb-probe "$ADB_HOST" "$ADB_PORT" \
    2>/dev/null
}

ADB_RECOVERY_DEADLINE=0

wait_for_server() {
  local attempt
  for ((attempt = 0; attempt < 4; attempt++)); do
    if ((ADB_RECOVERY_DEADLINE > 0 && SECONDS >= ADB_RECOVERY_DEADLINE)); then
      return 1
    fi
    if server_reachable; then
      return 0
    fi
    sleep 0.1
  done
  return 1
}

# Give a cold Windows daemon time to start, while bounding all recovery together.
run_windows_adb() {
  local requested_seconds="$1"
  shift
  local remaining_seconds=$((ADB_RECOVERY_DEADLINE - SECONDS))
  if ((remaining_seconds <= 0)); then
    return 1
  fi
  if ((requested_seconds < remaining_seconds)); then
    remaining_seconds="$requested_seconds"
  fi
  "$TIMEOUT_BIN" --kill-after=0.2s "${remaining_seconds}s" "$WINDOWS_ADB" "$@" >/dev/null 2>&1
}

# NAT 下 Windows localhost 不会映射到 WSL。Windows adb 持有 USB，项目内 Linux adb
# 只作 client，并通过默认网关对应的 Windows host 地址访问 smart socket。
if ! server_reachable; then
  if [[ -x "$WINDOWS_ADB" ]]; then
    ADB_RECOVERY_DEADLINE=$((SECONDS + 12))
    # Cold startup can exceed two seconds; all retries share a twelve-second budget.
    run_windows_adb 8 -a -P "$ADB_PORT" start-server || true
    if ! wait_for_server; then
      # 普通 start-server 不会改变一个已存在的 loopback-only server；只在该 server
      # 对当前 WSL 不可达时重启为 NAT 可达监听。
      run_windows_adb 1 -P "$ADB_PORT" kill-server || true
      run_windows_adb 8 -a -P "$ADB_PORT" start-server || true
      wait_for_server || true
    fi
  fi
fi

if ! server_reachable; then
  printf 'ADB server 不可达：%s:%s。\n' "$ADB_HOST" "$ADB_PORT" >&2
  printf '%s\n' \
    "请检查 spatialstudio.local.toml 的 adb.windows_executable：$WINDOWS_ADB，并确认 Windows 防火墙允许 WSL 访问端口 $ADB_PORT。" >&2
  exit 1
fi

exec "$ADB_BIN" -H "$ADB_HOST" -P "$ADB_PORT" "$@"
