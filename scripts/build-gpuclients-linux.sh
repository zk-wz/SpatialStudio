#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot

tool_dir="$TOOLS_DIR/gpu-probes"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
out_dir="$REPO_ROOT/SpatialStudio/app/build/nativeBinaries/arm64-v8a"
if [[ ! -x "$tool_dir/guest-vk-probe" || ! -x "$tool_dir/guest-egl-probe" || ! -x "$tool_dir/guest-render-demo" || "$REPO_ROOT/native/gpu-probes/render_demo.c" -nt "$tool_dir/guest-render-demo" || "$REPO_ROOT/native/gpu-probes/common.h" -nt "$tool_dir/guest-render-demo" || "$REPO_ROOT/scripts/mesa/build-gpuclients-in-wsl.sh" -nt "$tool_dir/guest-render-demo" || "${BASH_SOURCE[0]}" -nt "$tool_dir/guest-render-demo" ]]; then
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
demo_assets="$REPO_ROOT/SpatialStudio/app/build/generated/render-demo-assets/guest-bin"
mkdir -p "$demo_assets"
cp "$tool_dir/guest-render-demo" "$demo_assets/guest-render-demo"
"$readelf_bin" -h "$demo_assets/guest-render-demo" | grep -q 'Machine:.*AArch64' || die "render demo architecture mismatch"
"$readelf_bin" -d "$demo_assets/guest-render-demo" | grep -q NEEDED || die "render demo must use guest glibc/GPU libraries"
log "GPU clients ready"
