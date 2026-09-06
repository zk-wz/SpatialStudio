#!/usr/bin/env bash
set -euo pipefail

readonly SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"

if [[ "${SPATIAL_FAKE_ADB:-0}" == 1 ]]; then
    printf '%q ' "$@" >>"$SPATIAL_FAKE_ADB_LOG"
    printf '\n' >>"$SPATIAL_FAKE_ADB_LOG"
    joined=" $* "
    if [[ "$joined" == *" exec-out run-as "*" cat files/linux/home/.spatialstudio-test-apps/result-"* ]] &&
        [[ "${SPATIAL_FAKE_EMPTY_RESULT:-0}" != 1 || -f "$SPATIAL_FAKE_RESULT_ONCE" ]]; then
        printf '%s\n' \
            'schema=1' \
            'request_id=fake' \
            'mode=device' \
            'status=ready' \
            'exit_code=0' \
            'detail=fake device result' \
            'provision_version=6'
    elif [[ "$joined" == *" exec-out run-as "*" cat files/linux/home/.spatialstudio-test-apps/provision-"* ]]; then
        echo '[test-apps] fake log'
    elif [[ "$joined" == *" push "* ]]; then
        echo '1 file pushed' >&2
    elif [[ "$joined" == *" am startservice "* ]]; then
        echo 'Starting service: Intent { fake }'
    fi
    if [[ "$joined" == *" exec-out run-as "*" cat files/linux/home/.spatialstudio-test-apps/result-"* ]] &&
        [[ "${SPATIAL_FAKE_EMPTY_RESULT:-0}" == 1 ]]; then
        : >"$SPATIAL_FAKE_RESULT_ONCE"
    fi
    exit 0
fi

tmp_dir=$(mktemp -d "$REPO_DIR/tmp/test-provision-test-apps.XXXXXX")
readonly tmp_dir
trap 'rm -rf -- "$tmp_dir"' EXIT INT TERM
export SPATIAL_FAKE_ADB=1
export SPATIAL_FAKE_ADB_LOG="$tmp_dir/adb.log"
export ADB="$0"
export SERIAL=fake-device

"$SCRIPT_DIR/provision-test-apps-linux.sh" device >"$tmp_dir/output.log"

grep -q '^readonly PROVISION_VERSION=6$' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '^[[:space:]]*thunar$' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '^[[:space:]]*mousepad$' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '^[[:space:]]*gimp$' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '\[\[ -x /usr/local/bin/thunar \]\]' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '\[\[ -x /usr/local/bin/mousepad \]\]' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q '\[\[ -x /usr/local/bin/gimp \]\]' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -Fq 'rm -f "$PACMAN_SYNC_DIR"/*.db "$PACMAN_SYNC_DIR"/*.db.sig' \
    "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -Fq -- '--disable-download-timeout' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -Fq 'for attempt in 1 2 3' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -Fq 'write_mirrorlist' "$SCRIPT_DIR/assets/provision-test-apps-guest.sh"
grep -q -- '-a com.zkwz.spatialstudio.action.service.LAUNCH_ROOT_ARGV' "$SPATIAL_FAKE_ADB_LOG"
grep -Fq -- '--esa argv /usr/bin/bash\,/home/spatialdesktop/.spatialstudio-test-apps/provision.sh\,device\,' \
    "$SPATIAL_FAKE_ADB_LOG"
grep -q -- '--el timeout_ms 1800000' "$SPATIAL_FAKE_ADB_LOG"
grep -q '^\[test-apps\] 完成：ready$' "$tmp_dir/output.log"
if grep -Eq ' am (broadcast|start) ' "$SPATIAL_FAKE_ADB_LOG"; then
    echo '错误：设备部署器不应广播或启动 Activity' >&2
    exit 1
fi

export SPATIAL_FAKE_EMPTY_RESULT=1
export SPATIAL_FAKE_RESULT_ONCE="$tmp_dir/empty-result-seen"
rm -f "$SPATIAL_FAKE_RESULT_ONCE"
"$SCRIPT_DIR/provision-test-apps-linux.sh" device >"$tmp_dir/output-empty-first.log"
grep -q '^\[test-apps\] 完成：ready$' "$tmp_dir/output-empty-first.log"
[[ -f "$SPATIAL_FAKE_RESULT_ONCE" ]]

echo 'provision-test-apps host control test passed'
