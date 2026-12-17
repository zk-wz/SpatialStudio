#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
# shellcheck disable=SC1091
source "$SCRIPT_DIR/lib/project-config.sh"

usage() {
    cat <<'EOF'
用法：
  ./scripts/launch-guest-app-linux.sh <guest-program> [arg...]

通过 Debug APK 的显式 RuntimeProbeService 以结构化 argv 启动 Linux GUI 应用，
并等待一个新的 PICO Linux WindowContainer。不会发送 manifest broadcast。

设备、ADB 模式与超时读取根目录 spatialstudio.local.toml；Android applicationId 固定为
com.zkwz.spatialstudio.debug。
EOF
}

[[ $# -ge 1 ]] || { usage >&2; exit 64; }
[[ "${1:-}" != "-h" && "${1:-}" != "--help" ]] || { usage; exit 0; }

ADB="$SCRIPT_DIR/adb-linux.sh"
SERIAL="$(project_config_get device.serial)"
BASE_PACKAGE="com.zkwz.spatialstudio"
PKG="$BASE_PACKAGE.debug"
TIMEOUT_SECONDS="$(project_config_get timeouts.guest_launch_seconds)"
RUNTIME_SERVICE="$PKG/$BASE_PACKAGE.supervisor.RuntimeProbeService"
ACTION="$BASE_PACKAGE.action.service.LAUNCH_ARGV"

[[ -x "$ADB" ]] || { echo "错误：ADB 入口不存在或不可执行：$ADB" >&2; exit 66; }
[[ "$TIMEOUT_SECONDS" =~ ^[1-9][0-9]*$ ]] || {
    echo "错误：config 的 timeouts.guest_launch_seconds 必须是正整数" >&2
    exit 64
}

# Android shell 的 --esa 使用逗号分隔 String[]。拒绝有歧义的值，避免把一个
# argv 元素静默拆成多个参数；常见路径、URL 和命令无需额外 shell quoting。
argv_csv=""
for argument in "$@"; do
    [[ -n "$argument" ]] || { echo "错误：暂不支持空 argv 元素" >&2; exit 64; }
    case "$argument" in
        *','*|*$'\n'*|*$'\r'*)
            echo "错误：argv 元素不能包含逗号或换行：$argument" >&2
            exit 64
            ;;
    esac
    if [[ -z "$argv_csv" ]]; then
        argv_csv="$argument"
    else
        argv_csv+=",$argument"
    fi
done

mkdir -p "$REPO_DIR/tmp"
launch_log="$(mktemp "$REPO_DIR/tmp/guest-app-launch.XXXXXX.log")"
logcat_pid=""
keep_log=1

cleanup() {
    if [[ -n "$logcat_pid" ]] && kill -0 "$logcat_pid" 2>/dev/null; then
        kill "$logcat_pid" 2>/dev/null || true
        wait "$logcat_pid" 2>/dev/null || true
    fi
    if [[ "$keep_log" -eq 0 ]]; then
        rm -f -- "$launch_log"
    fi
}
trap cleanup EXIT INT TERM

# 先监听、再发 startservice，并只检查监听建立后的新日志，避免把历史窗口误判为本次成功。
serial_args=()
if [[ -n "$SERIAL" ]]; then
    serial_args=(-s "$SERIAL")
fi
debug_uid="$("$ADB" "${serial_args[@]}" shell run-as "$PKG" id -u)"
"$ADB" "${serial_args[@]}" logcat --uid="$debug_uid" -v brief -T 1 -s SpatialDesktop:I '*:S' >"$launch_log" 2>&1 &
logcat_pid=$!
sleep 1
kill -0 "$logcat_pid" 2>/dev/null || {
    echo "错误：无法启动 logcat 监听；日志：$launch_log" >&2
    exit 69
}
first_new_line=$(( $(wc -l < "$launch_log") + 1 ))

printf -v remote_command 'am startservice -n %q -a %q --esa argv %q' \
    "$RUNTIME_SERVICE" "$ACTION" "$argv_csv"
"$ADB" "${serial_args[@]}" shell "$remote_command"

deadline=$((SECONDS + TIMEOUT_SECONDS))
while (( SECONDS < deadline )); do
    new_log="$(tail -n "+$first_new_line" "$launch_log")"
    if grep -q 'window_host container_opened' <<<"$new_log"; then
        echo "启动成功：guest argv 已产生新的 Linux WindowContainer。"
        keep_log=0
        exit 0
    fi
    if grep -q 'guest_cmd_launch code=4008' <<<"$new_log"; then
        echo "错误：guest 进程启动失败。相关日志：" >&2
        grep -E 'guest_cmd_launch|guest_cmd_exit|container_open' <<<"$new_log" >&2 || true
        if grep -q 'guest_cmd_exit fields=.*exitCode=127' <<<"$new_log"; then
            echo "检测到 exitCode=127：guest 可执行文件或解释器不存在。" >&2
            echo "若目标是 Note 中的 mpv/imv/LibreOffice/Chromium，请先执行：" >&2
            echo "  ./scripts/provision-test-apps-linux.sh device" >&2
        fi
        echo "完整日志：$launch_log" >&2
        exit 70
    fi
    sleep 1
done

echo "错误：${TIMEOUT_SECONDS} 秒内没有观察到新的 Linux WindowContainer。" >&2
echo "startservice 只证明 Service 已收到请求，不能证明应用已出窗。相关日志：" >&2
tail -n "+$first_new_line" "$launch_log" | \
    grep -E 'guest_cmd_launch|guest_cmd_exit|container_open|compositor|session_' >&2 || true
echo "完整日志：$launch_log" >&2
exit 70
