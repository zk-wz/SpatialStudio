#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot

binary="$TOOLS_DIR/package-service/package-service"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
stamp="$TOOLS_DIR/package-service/inputs.sha256"
input_hash="$(
    cd "$REPO_ROOT"
    sha256sum native/package-service/package-service.c native/package-service/*.h \
        scripts/build-package-service-linux.sh scripts/guest-base/build-package-service-in-wsl.sh \
        | sha256sum | cut -d ' ' -f 1
)"
if [[ ! -x "$binary" || ! -f "$stamp" || "$(cat "$stamp")" != "$input_hash" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-package-service-in-wsl.sh
    require_file "$binary"
fi
require_file "$binary"
readelf_bin="$(ndk_bin llvm-readelf)"
elf_header="$($readelf_bin -h "$binary")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "package-service is not AArch64"
printf '%s\n' "$input_hash" > "$stamp"
mkdir -p "$asset_dir"
cp "$binary" "$asset_dir/package-service"
log "package-service ready"
