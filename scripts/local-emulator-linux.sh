#!/usr/bin/env bash
# Starts the local AArch64 GUI environment from the exact assets in one APK.

set -euo pipefail
readonly SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
readonly REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
# shellcheck disable=SC1091
source "$SCRIPT_DIR/lib/project-config.sh"

export BENCH_EMULATOR_ASSET_MODE=apk
export BENCH_EMULATOR_APK="$(project_config_path local_emulator.apk)"
export BENCH_EMULATOR_REQUIRE_APK_STATE=1

if [[ $# -eq 0 ]]; then
    set -- gui
fi
if [[ "$1" == gui || "$1" == gui-x11-smoke ]]; then
    export DISPLAY="$("$SCRIPT_DIR/xserver-linux.sh" ensure)"
fi
exec "$SCRIPT_DIR/benchmark-emulator-linux.sh" "$@"
