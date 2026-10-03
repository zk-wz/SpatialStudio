#!/usr/bin/env bash
set -euo pipefail
readonly SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
usage() {
    cat <<'EOF'
用法：./scripts/provision-test-apps-linux.sh local|device
local：在显式本地 GUI 对照环境安装测试软件，不作为产品审核证据。
device：启动本地应用中心、配置真机访问，通过 Debug 客户端安装当前 Mousepad 候选。
设备只使用签名项目目录和独立 HTTPS 直链；终端默认内置。需要已安装 Debug APK/rootfs。
EOF
}
[[ $# -eq 1 ]] || { usage >&2; exit 64; }
case "$1" in
    local) exec "$SCRIPT_DIR/local-emulator-linux.sh" provision-test-apps ;;
    device)
        readonly PYTHON_BIN="$(command -v python3)"
        "$PYTHON_BIN" "$REPO_DIR/AppCenterServer/scripts/service.py" start
        "$PYTHON_BIN" "$REPO_DIR/AppCenterServer/scripts/device.py"
        exec "$PYTHON_BIN" "$SCRIPT_DIR/appcenter_device_gate.py" --mode install
        ;;
    -h|--help|help) usage ;;
    *) usage >&2; exit 64 ;;
esac
