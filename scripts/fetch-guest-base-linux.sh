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
configuration_file="$DOWNLOADS_DIR/guest-base/build-inputs.json"
configuration="$(python3 - "$REPO_ROOT/versions/manifest.json" <<'PY'
import json
import sys
with open(sys.argv[1], encoding="utf-8") as stream:
    upstream = json.load(stream)["upstream"]
base = upstream["guestBase"]
value = {key: base[key] for key in ("packages", "repositories", "mirrors", "yay", "revision")}
value["rootfsAsset"] = upstream["rootfs"]["asset"]
print(json.dumps(value, sort_keys=True, ensure_ascii=False))
PY
)"
[[ -f "$rootfs_manifest" ]] || bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
rebuild=0
if [[ ! -s "$artifact" || ! -s "$manifest" ]]; then
    rebuild=1
fi
if [[ ! -f "$configuration_file" ]] || [[ "$(cat "$configuration_file")" != "$configuration" ]]; then
    rebuild=1
fi
for input in "$REPO_ROOT/scripts/lib/build-inputs.sh" "$recipe" "${rootfs_manifest%/*}"/rootfs-*.tar.zst; do
    if [[ "$input" -nt "$artifact" ]]; then
        rebuild=1
    fi
done
if (( rebuild )); then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
fi
require_file "$artifact"
require_file "$manifest"
printf '%s\n' "$configuration" > "$configuration_file"
mkdir -p "$asset_dir"
cp "$artifact" "$asset_dir/guest-base.tar.zst"
cp "$manifest" "$asset_dir/guest-base-manifest.json"
log "guest-base installed and packaged"
