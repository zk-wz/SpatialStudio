#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="$(build_input upstream.mesa.version)"
artifact="$DOWNLOADS_DIR/mesa-artifacts/gpu-mesa.tar.zst"
asset="$REPO_ROOT/$(build_input upstream.mesa.artifact)"
mkdir -p "$TMPDIR"
bash "$REPO_ROOT/scripts/fetch-mesa-source-linux.sh"
# An existing archive may belong to another sysroot, patch set or toolchain.
SPATIAL_BUILD_DOMAIN=host REPO_DIR="$REPO_ROOT" bash "$REPO_ROOT/scripts/mesa/build-in-wsl.sh"
require_file "$artifact"

check_dir="$(mktemp -d "$TMPDIR/mesa-elf.XXXXXXXX")"
trap 'rm -rf "$check_dir"' EXIT
tar -xf "$artifact" -C "$check_dir"
require_file "$check_dir/lib/libgallium-$version.so"
require_command readelf
mapfile -t libs < <(find "$check_dir/lib" -maxdepth 1 -type f -name '*.so*' -print)
(( ${#libs[@]} > 0 )) || die "Mesa artifact contains no shared libraries"
declare -A needed_allowlist=()
for needed in \
    libc.so.6 libm.so.6 libdl.so.2 libpthread.so.0 librt.so.1 \
    ld-linux-aarch64.so.1 libstdc++.so.6 libgcc_s.so.1 \
    libz.so.1 libzstd.so.1 libexpat.so.1 libxml2.so.2 \
    libdrm.so.2 libdrm_freedreno.so.2 libudev.so.1 \
    libwayland-client.so.0 libwayland-egl.so.1 libffi.so.8; do
    needed_allowlist["$needed"]=1
done
for lib in "${libs[@]}"; do
    elf_header="$(readelf -h "$lib")"
    grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "not AArch64: $lib"
    grep -q 'Type:.*DYN' <<<"$elf_header" || die "not DYN: $lib"
    dynamic="$(readelf -d "$lib")"
    while IFS= read -r needed; do
        [[ -n "$needed" ]] || continue
        [[ -n "${needed_allowlist[$needed]:-}" || "$needed" == "libgallium-$version.so" ]] || \
            die "$(basename "$lib"): NEEDED $needed not in whitelist"
    done < <(sed -n 's/.*(NEEDED).*\[\([^]]*\)\].*/\1/p' <<<"$dynamic")
    while IFS= read -r rpath; do
        [[ -z "$rpath" || "$rpath" =~ ^\$ORIGIN(/[^:]*)?$ ]] || \
            die "$(basename "$lib"): unexpected RPATH [$rpath]"
    done < <(sed -nE 's/.*\((RPATH|RUNPATH)\).*\[([^]]*)\].*/\2/p' <<<"$dynamic")
    if grep -Eq 'com\.termux|/data/|/system/' <<<"$dynamic"; then
        die "$(basename "$lib"): forbidden Android/Termux path"
    fi
done
mkdir -p "$(dirname "$asset")"
install -m 0644 "$artifact" "$asset.part"
mv -f "$asset.part" "$asset"
log "Mesa asset ready: $asset"
