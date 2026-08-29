#!/usr/bin/env bash
# Starts the local AArch64 GUI environment from the exact assets in one APK.

set -euo pipefail
readonly SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"

export BENCH_EMULATOR_ASSET_MODE=apk
export BENCH_EMULATOR_REQUIRE_APK_STATE=1

if [[ $# -eq 0 ]]; then
    set -- gui
fi
if [[ "$1" == gui || "$1" == gui-x11-smoke ]]; then
    export DISPLAY="$("$SCRIPT_DIR/xserver-linux.sh" ensure)"
fi
exec "$SCRIPT_DIR/benchmark-emulator-linux.sh" "$@"
