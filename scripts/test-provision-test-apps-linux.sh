#!/usr/bin/env bash
set -euo pipefail
readonly SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
mkdir -p "$REPO_DIR/tmp"
TEST_DIR=$(mktemp -d "$REPO_DIR/tmp/test-provision-routing.XXXXXX")
trap 'rm -rf "$TEST_DIR"' EXIT
mkdir "$TEST_DIR/bin"
cat >"$TEST_DIR/bin/python3" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$*" >>"$ROUTING_TEST_LOG"
exit "${ROUTING_TEST_EXIT:-0}"
STUB
chmod +x "$TEST_DIR/bin/python3"
export ROUTING_TEST_LOG="$TEST_DIR/calls"
export PATH="$TEST_DIR/bin:$PATH"
"$SCRIPT_DIR/provision-test-apps-linux.sh" device
mapfile -t calls <"$ROUTING_TEST_LOG"
[[ ${#calls[@]} == 3 ]]
[[ "${calls[0]}" == "$REPO_DIR/AppCenterServer/scripts/service.py start" ]]
[[ "${calls[1]}" == "$REPO_DIR/AppCenterServer/scripts/device.py" ]]
[[ "${calls[2]}" == "$REPO_DIR/scripts/appcenter_device_gate.py --mode install" ]]
: >"$ROUTING_TEST_LOG"
export ROUTING_TEST_EXIT=17
if "$SCRIPT_DIR/provision-test-apps-linux.sh" device; then
    echo 'FAIL: 服务启动失败仍继续安装' >&2; exit 1
else
    [[ $? == 17 ]]
fi
[[ $(wc -l <"$ROUTING_TEST_LOG") == 1 ]]
: >"$ROUTING_TEST_LOG"
"$SCRIPT_DIR/provision-test-apps-linux.sh" --help >/dev/null
[[ ! -s "$ROUTING_TEST_LOG" ]]
if bash "$SCRIPT_DIR/assets/provision-test-apps-guest.sh" device test >/dev/null 2>&1; then
    echo 'FAIL: guest 本地安装器接受 device' >&2; exit 1
else
    [[ $? == 64 ]]
fi
if "$SCRIPT_DIR/provision-test-apps-linux.sh" invalid >/dev/null 2>&1; then
    echo 'FAIL: 非法目标未拒绝' >&2; exit 1
else
    [[ $? == 64 ]]
fi
[[ ! -s "$ROUTING_TEST_LOG" ]]
echo 'PASS: 真机入口使用应用中心；前置失败立即结束；本地安装器拒绝 device；帮助及非法参数不触发设备动作。'
