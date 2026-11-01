#!/usr/bin/env bash
# Prepare locally installed packages; no frozen developer-machine inputs.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
(( $# == 0 )) || die "usage: fetch-guest-base-linux.sh"
artifact="$DOWNLOADS_DIR/guest-base/guest-base.tar.zst"
manifest="$DOWNLOADS_DIR/guest-base/guest-base-manifest.json"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-base-asset"
rootfs_manifest="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json"
recipe="$REPO_ROOT/scripts/guest-base/build-in-wsl.sh"
[[ -f "$rootfs_manifest" ]] || bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
rebuild=0
if [[ ! -s "$artifact" || ! -s "$manifest" ]]; then
    rebuild=1
fi
for input in "$recipe" "${rootfs_manifest%/*}"/rootfs-*.tar.zst; do
    if [[ "$input" -nt "$artifact" ]]; then
        rebuild=1
    fi
done
if (( rebuild )); then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
fi
require_file "$artifact"
require_file "$manifest"
mkdir -p "$asset_dir"
cp "$artifact" "$asset_dir/guest-base.tar.zst"
cp "$manifest" "$asset_dir/guest-base-manifest.json"
log "guest-base installed and packaged"
