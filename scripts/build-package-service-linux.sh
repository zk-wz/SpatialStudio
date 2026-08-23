#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

binary="$TOOLS_DIR/package-service/package-service"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
if [[ ! -x "$binary" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-package-service-in-wsl.sh
fi
require_file "$binary"
readelf_bin="$(ndk_bin llvm-readelf)"
elf_header="$($readelf_bin -h "$binary")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "package-service is not AArch64"
mkdir -p "$asset_dir"
cp "$binary" "$asset_dir/package-service"
log "package-service ready"
