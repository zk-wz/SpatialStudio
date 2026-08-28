#!/usr/bin/env bash
# Starts the local AArch64 GUI environment from the exact assets in one APK.

set -euo pipefail
readonly SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
readonly REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

export BENCH_EMULATOR_ASSET_MODE=apk
export BENCH_EMULATOR_APK="${LOCAL_EMULATOR_APK:-$REPO_ROOT/SpatialStudio/app/build/outputs/apk/debug/app-debug.apk}"
export BENCH_EMULATOR_REQUIRE_APK_STATE=1

if [[ $# -eq 0 ]]; then
    set -- gui
fi
exec "$SCRIPT_DIR/benchmark-emulator-linux.sh" "$@"
