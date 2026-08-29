#!/usr/bin/env bash
set -euo pipefail

readonly SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
readonly GUEST_INSTALLER="$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
# shellcheck disable=SC1091
source "$SCRIPT_DIR/lib/project-config.sh"

usage() {
    cat <<'EOF'
用法：
  ./scripts/provision-test-apps-linux.sh local
  ./scripts/provision-test-apps-linux.sh device

一次性安装测试所需的 mpv、imv、LibreOffice、Chromium、Thunar、Mousepad、GIMP、
GTK/Glycin 与字体，并部署 Android/PRoot 测试兼容包装器。首次运行会执行完整签名
pacman -Syu，可能下载数百 MiB；后续运行会核验持久 rootfs 中的包、真实二进制和包装器，
完整时快速跳过。

local  修改 tmp/benchmark-emulator/ 中已导入的持久本地模拟器文件系统。
device 修改指定 Debug APK 的持久 Linux rootfs；不启动 Activity、不发送广播、不打开窗口。
EOF
}

[[ $# -eq 1 ]] || { usage >&2; exit 64; }
[[ -f "$GUEST_INSTALLER" ]] || {
    echo "错误：guest 安装器不存在：$GUEST_INSTALLER" >&2
    exit 66
}

target=$1
case "$target" in
    local)
        exec "$SCRIPT_DIR/local-emulator-linux.sh" provision-test-apps
        ;;
    device) ;;
    -h|--help|help)
        usage
        exit 0
        ;;
    *)
        usage >&2
        exit 64
        ;;
esac

if [[ "${SPATIAL_FAKE_ADB:-0}" == 1 ]]; then
    readonly ADB="${ADB:?测试必须提供 ADB}"
    readonly SERIAL="${SERIAL:-}"
    readonly PKG="${PKG:-com.zkwz.spatialstudio}"
else
    readonly ADB="$SCRIPT_DIR/adb-linux.sh"
    readonly SERIAL="$(project_config_get device.serial)"
    readonly PKG="com.zkwz.spatialstudio"
fi
readonly RUNTIME_SERVICE="$PKG/.supervisor.RuntimeProbeService"
readonly ACTION="$PKG.action.service.LAUNCH_ROOT_ARGV"
readonly PRIVATE_DIR=files/linux/home/.spatialstudio-test-apps
readonly GUEST_DIR=/home/spatialdesktop/.spatialstudio-test-apps
readonly REMOTE_STAGING=/data/local/tmp/spatialstudio-provision-test-apps.sh
readonly REQUEST_ID="device-$(date -u +%Y%m%dT%H%M%SZ)-$$"
readonly PRIVATE_RESULT="$PRIVATE_DIR/result-$REQUEST_ID.env"
readonly PRIVATE_LOG="$PRIVATE_DIR/provision-$REQUEST_ID.log"
readonly RESULT_REPORT="$REPO_DIR/tmp/test-app-provision-$REQUEST_ID.env"
readonly LOG_REPORT="$REPO_DIR/tmp/test-app-provision-$REQUEST_ID.log"

[[ -x "$ADB" ]] || { echo "错误：ADB 入口不存在或不可执行：$ADB" >&2; exit 66; }
mkdir -p "$REPO_DIR/tmp"

serial_args=()
if [[ -n "$SERIAL" ]]; then
    serial_args=(-s "$SERIAL")
fi

cleanup() {
    "$ADB" "${serial_args[@]}" shell rm -f "$REMOTE_STAGING" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

echo "[test-apps] 部署固定 guest 安装器（不会启动 Activity 或发送广播）"
"$ADB" "${serial_args[@]}" push "$GUEST_INSTALLER" "$REMOTE_STAGING" >/dev/null
"$ADB" "${serial_args[@]}" shell chmod 0644 "$REMOTE_STAGING"
"$ADB" "${serial_args[@]}" shell run-as "$PKG" mkdir -p "$PRIVATE_DIR"
"$ADB" "${serial_args[@]}" shell run-as "$PKG" cp "$REMOTE_STAGING" "$PRIVATE_DIR/provision.sh"
"$ADB" "${serial_args[@]}" shell run-as "$PKG" chmod 0755 "$PRIVATE_DIR/provision.sh"
"$ADB" "${serial_args[@]}" shell run-as "$PKG" rm -f "$PRIVATE_RESULT" "$PRIVATE_LOG"

argv_csv="/usr/bin/bash,$GUEST_DIR/provision.sh,device,$REQUEST_ID"
service_output=$("$ADB" "${serial_args[@]}" shell am startservice \
    -n "$RUNTIME_SERVICE" -a "$ACTION" \
    --esa argv "$argv_csv" --el timeout_ms 1800000)
printf '%s\n' "$service_output"
if grep -Eqi '(^|[[:space:]])(error:|permission denial|not found)' <<<"$service_output"; then
    echo "错误：Debug RuntimeProbeService 未能启动" >&2
    exit 69
fi

echo "[test-apps] 安装任务已提交；首次完整 Syu 可能需要较长时间"
deadline=$((SECONDS + 1800))
next_update=$SECONDS
while ((SECONDS < deadline)); do
    if "$ADB" "${serial_args[@]}" exec-out run-as "$PKG" cat "$PRIVATE_RESULT" \
        >"$RESULT_REPORT.tmp" 2>/dev/null; then
        tr -d '\r' <"$RESULT_REPORT.tmp" >"$RESULT_REPORT.candidate"
        if [[ -s "$RESULT_REPORT.candidate" ]] &&
            grep -q '^status=' "$RESULT_REPORT.candidate" &&
            grep -q '^exit_code=' "$RESULT_REPORT.candidate"; then
            mv -f "$RESULT_REPORT.candidate" "$RESULT_REPORT"
            rm -f "$RESULT_REPORT.tmp"
            break
        fi
        rm -f "$RESULT_REPORT.tmp" "$RESULT_REPORT.candidate"
    fi
    if ((SECONDS >= next_update)); then
        echo "[test-apps] 仍在执行；guest 日志：$GUEST_DIR/provision-$REQUEST_ID.log"
        next_update=$((SECONDS + 20))
    fi
    sleep 2
done

[[ -f "$RESULT_REPORT" ]] || {
    echo "错误：30 分钟内未取得部署结果" >&2
    "$ADB" "${serial_args[@]}" exec-out run-as "$PKG" cat "$PRIVATE_LOG" \
        >"$LOG_REPORT" 2>/dev/null || true
    [[ ! -s "$LOG_REPORT" ]] || tail -n 80 "$LOG_REPORT" >&2
    exit 70
}

"$ADB" "${serial_args[@]}" exec-out run-as "$PKG" cat "$PRIVATE_LOG" \
    >"$LOG_REPORT" 2>/dev/null || true
status=$(sed -n 's/^status=//p' "$RESULT_REPORT" | tail -n 1)
exit_code=$(sed -n 's/^exit_code=//p' "$RESULT_REPORT" | tail -n 1)
if [[ "$exit_code" != 0 || ( "$status" != ready && "$status" != already-ready ) ]]; then
    echo "错误：测试软件部署失败（status=${status:-missing}, exit=${exit_code:-missing}）" >&2
    [[ ! -s "$LOG_REPORT" ]] || tail -n 100 "$LOG_REPORT" >&2
    echo "结果：$RESULT_REPORT" >&2
    echo "日志：$LOG_REPORT" >&2
    exit 70
fi

echo "[test-apps] 完成：$status"
echo "结果：$RESULT_REPORT"
echo "日志：$LOG_REPORT"
