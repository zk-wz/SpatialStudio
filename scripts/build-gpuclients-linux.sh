#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot

tool_dir="$TOOLS_DIR/gpu-probes"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
out_dir="$REPO_ROOT/SpatialStudio/app/build/nativeBinaries/arm64-v8a"
if [[ ! -x "$tool_dir/guest-vk-probe" || ! -x "$tool_dir/guest-egl-probe" || "$REPO_ROOT/native/gpu-probes/vk_probe.c" -nt "$tool_dir/guest-vk-probe" || "$REPO_ROOT/native/gpu-probes/egl_probe.c" -nt "$tool_dir/guest-egl-probe" || "$REPO_ROOT/native/gpu-probes/common.h" -nt "$tool_dir/guest-vk-probe" || "$REPO_ROOT/scripts/mesa/build-gpuclients-in-wsl.sh" -nt "$tool_dir/guest-vk-probe" || "${BASH_SOURCE[0]}" -nt "$tool_dir/guest-vk-probe" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/mesa/build-gpuclients-in-wsl.sh
fi
readelf_bin="$(ndk_bin llvm-readelf)"
mkdir -p "$asset_dir" "$out_dir"
for name in guest-vk-probe guest-egl-probe; do
    binary="$tool_dir/$name"
    require_file "$binary"
    elf_header="$($readelf_bin -h "$binary")"
    elf_dynamic="$($readelf_bin -d "$binary")"
    grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "$name is not AArch64"
    grep -q NEEDED <<<"$elf_dynamic" || die "$name must be dynamically linked"
    cp "$binary" "$asset_dir/$name"
    cp "$binary" "$out_dir/$name"
done
log "GPU clients ready"
