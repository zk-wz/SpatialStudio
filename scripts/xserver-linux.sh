#!/usr/bin/env bash
set -euo pipefail

readonly SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly CONFIG_READER="$SCRIPT_DIR/lib/project_config.py"

usage() {
    cat <<'EOF'
用法：
  ./scripts/xserver-linux.sh ensure

读取 spatialstudio.local.toml 的 [windows.xserver]。DISPLAY 已可达时直接复用；
不可达且 auto_start=true 时执行配置的 Windows X Server，否则返回明确错误。
成功时只在 stdout 输出最终 DISPLAY，便于调用方 export。
EOF
}

[[ $# -eq 1 && "$1" == ensure ]] || { usage >&2; exit 64; }

if xserver_config_output="$(python3 "$CONFIG_READER" xserver-values)"; then
    mapfile -t XSERVER_CONFIG <<<"$xserver_config_output"
else
    exit $?
fi
if (( ${#XSERVER_CONFIG[@]} < 4 )); then
    echo "无法读取完整的 [windows.xserver] 本机配置。" >&2
    exit 78
fi

auto_start="${XSERVER_CONFIG[0]}"
executable="${XSERVER_CONFIG[1]}"
display_setting="${XSERVER_CONFIG[2]}"
wait_seconds="${XSERVER_CONFIG[3]}"
arguments=("${XSERVER_CONFIG[@]:4}")

resolve_windows_host() {
    local destination route_kind gateway _
    while read -r destination route_kind gateway _; do
        if [[ "$destination" == default && "$route_kind" == via && -n "$gateway" ]]; then
            printf '%s\n' "$gateway"
            return 0
        fi
    done < <(ip -4 route show default)
    return 1
}

case "$display_setting" in
    inherit) display="${DISPLAY:-}" ;;
    auto)
        windows_host="$(resolve_windows_host)" || {
            echo "无法从 WSL 默认路由解析 Windows host；请配置 windows.xserver.display。" >&2
            exit 78
        }
        display="$windows_host:0.0"
        ;;
    *) display="$display_setting" ;;
esac

[[ -n "$display" ]] || {
    echo "DISPLAY 为空；请设置当前 shell 的 DISPLAY 或编辑 windows.xserver.display。" >&2
    exit 78
}

display_reachable() {
    local target=$1 host display_number port
    display_number="${target##*:}"
    display_number="${display_number%%.*}"
    [[ "$display_number" =~ ^[0-9]+$ ]] || return 1
    if [[ "$target" == :* ]]; then
        [[ -S "/tmp/.X11-unix/X$display_number" ]]
        return
    fi
    host="${target%%:*}"
    port=$((6000 + display_number))
    timeout 0.5 "$BASH" -c 'exec 3<>"/dev/tcp/$1/$2"' xserver-probe "$host" "$port" \
        2>/dev/null
}

if ! display_reachable "$display"; then
    if [[ "$auto_start" != true ]]; then
        echo "X Server 不可达（DISPLAY=$display），且 windows.xserver.auto_start=false。" >&2
        exit 69
    fi
    [[ -x "$executable" ]] || {
        echo "配置的 Windows X Server 不存在或不可执行：$executable" >&2
        exit 66
    }
    "$executable" "${arguments[@]}" >/dev/null 2>&1 &
    for ((attempt = 0; attempt < wait_seconds * 10; attempt++)); do
        if display_reachable "$display"; then
            printf 'Windows X Server 已启动：%s\n' "$display" >&2
            printf '%s\n' "$display"
            exit 0
        fi
        sleep 0.1
    done
    echo "Windows X Server 在 ${wait_seconds}s 内未使 DISPLAY=$display 可达。" >&2
    exit 69
fi

printf '%s\n' "$display"
