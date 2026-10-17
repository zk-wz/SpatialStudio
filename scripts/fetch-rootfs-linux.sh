#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

source_url="http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz"
source_sha="42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319"
asset_name="rootfs-20260815.tar.zst"
asset_sha_expected="4bfe94c2c99229393edf831a6aa0e639c83aa6430ef76e880fd4910a659f319c"
cache_dir="$DOWNLOADS_DIR/archlinuxarm"
source_tar="$cache_dir/ArchLinuxARM-aarch64-latest.tar.gz"
asset_dir="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs"
asset="$asset_dir/$asset_name"
stats="$cache_dir/transcode-20260815.json"
asset_partial="$asset.partial"
stats_partial="$stats.partial"

mkdir -p "$asset_dir"
asset_sha=""
if [[ -f "$asset" ]]; then
    asset_sha="$(sha256sum "$asset" | awk '{print $1}')"
fi
if [[ ! -f "$stats" || "$asset_sha" != "$asset_sha_expected" ]]; then
    download_file "$source_url" "$source_tar" "$source_sha"
    rm -f "$asset_partial" "$stats_partial"
    cargo +1.88.0 run --release --quiet \
        --manifest-path "$REPO_ROOT/native/crates/rootfs-transcode/Cargo.toml" -- \
        "$source_tar" "$asset_partial" "$stats_partial"
    partial_sha="$(sha256sum "$asset_partial" | awk '{print $1}')"
    [[ "$partial_sha" == "$asset_sha_expected" ]] || \
        die "rootfs asset hash mismatch: expected $asset_sha_expected, got $partial_sha"
    mv -f "$asset_partial" "$asset"
    mv -f "$stats_partial" "$stats"
fi
require_file "$stats"
asset_sha="$(sha256sum "$asset" | awk '{print $1}')"
[[ "$asset_sha" == "$asset_sha_expected" ]] || \
    die "rootfs asset hash mismatch: expected $asset_sha_expected, got $asset_sha"
python3 - "$stats" "$asset_dir/rootfs-manifest.json" "$source_url" "$source_sha" "$asset_sha" <<'PY'
import json
import sys

stats_path, output, source_url, source_sha, asset_sha = sys.argv[1:]
with open(stats_path, encoding="utf-8") as stream:
    stats = json.load(stream)
manifest = {
    "schemaVersion": 1,
    "sourceUrl": source_url,
    "sourceSha256": source_sha,
    "assetSha256": asset_sha,
    "fetchedAt": "2026-08-15",
    "rootfsVersion": "20260815",
    "entryCount": int(stats["entryCount"]),
    "totalBytes": int(stats["totalBytes"]),
    "requiredElfs": ["usr/bin/bash", "usr/lib/ld-linux-aarch64.so.1"],
    "requiredSymlinks": [
        {"name": item[0], "target": item[1]}
        for item in stats.get("topLevelSymlinks", [])
    ],
}
with open(output, "w", encoding="utf-8") as stream:
    json.dump(manifest, stream, ensure_ascii=False, indent=2)
    stream.write("\n")
PY
log "rootfs asset ready: $asset"
