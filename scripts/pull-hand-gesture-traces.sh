#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib/linux-common.sh"
mkdir -p "$REPO_ROOT/tmp/hand-gesture-traces"
trace_archive="$REPO_ROOT/tmp/hand-gesture-traces/$(date -u +%Y%m%dT%H%M%S%N).tar"
if ! "$REPO_ROOT/scripts/adb-linux.sh" exec-out run-as com.zkwz.spatialstudio.debug tar -C no_backup/hand-gesture-right-capture-v1/traces -cf - . > "$trace_archive"; then
    rm -f -- "$trace_archive"
    exit 1
fi
if ! tar -tf "$trace_archive" > /dev/null; then
    rm -f -- "$trace_archive"
    exit 1
fi
printf '轨迹归档已复制，设备文件保留：%s\n' "$trace_archive"
