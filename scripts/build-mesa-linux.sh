#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="26.2.2"
tarball="$DOWNLOADS_DIR/mesa/mesa-$version.tar.xz"
artifact="$DOWNLOADS_DIR/mesa-artifacts/gpu-mesa.tar.zst"
asset="$REPO_ROOT/SpatialStudio/app/mesa-asset/gpu-mesa.tar.zst"
download_file "https://archive.mesa3d.org/mesa-$version.tar.xz" "$tarball" \
    "eeb29ca7e56cfaa8e8a79538dcf834e3b18e501c31bef5145e959ea437cc4216"

require_command patch
require_command tar
verify_dir="$TMPDIR/mesa-patch-check-$$"
rm -rf "$verify_dir"
mkdir -p "$verify_dir"
mapfile -t mesa_patch_files < <(sed -n 's|^+++ b/||p' "$REPO_ROOT"/upstream/patches/mesa/*.patch | LC_ALL=C sort -u)
tar_members=()
for rel in "${mesa_patch_files[@]}"; do
    tar_members+=("mesa-$version/$rel")
done
(( ${#tar_members[@]} > 0 )) || die "Mesa patches list no files"
tar -xf "$tarball" -C "$verify_dir" "${tar_members[@]}"
apply_patches_dir "$verify_dir/mesa-$version" "$REPO_ROOT/upstream/patches/mesa"
apply_patches_dir "$verify_dir/mesa-$version" "$REPO_ROOT/upstream/patches/mesa"
rm -rf "$verify_dir"
log "Mesa $version patches apply cleanly"

if [[ ! -f "$artifact" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/mesa/build-in-wsl.sh
fi
require_file "$artifact"

check_dir="$DOWNLOADS_DIR/mesa-artifacts/elf-check-linux"
rm -rf "$check_dir"
mkdir -p "$check_dir"
tar -xf "$artifact" -C "$check_dir"
require_file "$check_dir/lib/libgallium-$version.so"
readelf_bin="$(ndk_bin llvm-readelf)"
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
    elf_header="$($readelf_bin -h "$lib")"
    grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "not AArch64: $lib"
    grep -q 'Type:.*DYN' <<<"$elf_header" || die "not DYN: $lib"
    dynamic="$($readelf_bin -d "$lib")"
    while IFS= read -r needed; do
        [[ -n "$needed" ]] || continue
        [[ -n "${needed_allowlist[$needed]:-}" || "$needed" =~ ^libgallium-[0-9.]+\.so$ ]] || \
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
rm -rf "$check_dir"
mkdir -p "$(dirname "$asset")"
cp "$artifact" "$asset"
log "Mesa asset ready: $asset"
