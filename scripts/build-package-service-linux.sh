#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot

binary="$TOOLS_DIR/package-service/package-service"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
stamp="$TOOLS_DIR/package-service/inputs-state.json"
input_state="$(python3 "$REPO_ROOT/scripts/lib/build_state.py" "$TOOLS_DIR/arch-arm-sysroot/.final-artifacts" \
    "$REPO_ROOT/native/package-service/package-service.c" "$REPO_ROOT"/native/package-service/*.h \
    "$REPO_ROOT/scripts/build-package-service-linux.sh" "$REPO_ROOT/scripts/guest-base/build-package-service-in-wsl.sh")"
if [[ ! -x "$binary" || ! -f "$stamp" || "$(cat "$stamp")" != "$input_state" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-package-service-in-wsl.sh
    require_file "$binary"
fi
require_file "$binary"
readelf_bin="$(ndk_bin llvm-readelf)"
elf_header="$($readelf_bin -h "$binary")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "package-service is not AArch64"
printf '%s\n' "$input_state" > "$stamp"
mkdir -p "$asset_dir"
cp "$binary" "$asset_dir/package-service"
log "package-service ready"
