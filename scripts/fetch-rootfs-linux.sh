#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$REPO_ROOT/scripts/lib/build-inputs.sh"

source_url="$(build_input upstream.rootfs.url)"
source_sha_expected="$(build_input upstream.rootfs.sha256)"
rootfs_version="$(build_input upstream.rootfs.rootfsVersion)"
rust_version="$(build_input rust.toolchain)"
asset_name="$(build_input upstream.rootfs.asset)"
cache_dir="$DOWNLOADS_DIR/archlinuxarm"
source_tar="$cache_dir/$(build_input upstream.rootfs.sourceArchive)"
asset_dir="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs"
asset="$asset_dir/$asset_name"
stats="$cache_dir/transcode-$rootfs_version.json"
asset_partial="$asset.partial"
stats_partial="$stats.partial"

mkdir -p "$asset_dir" "$cache_dir"
if [[ ! -s "$source_tar" ]]; then
    curl --fail --location --retry 5 --output "$source_tar.partial" "$source_url"
    [[ -s "$source_tar.partial" ]] || die "rootfs download is empty"
    printf '%s  %s\n' "$source_sha_expected" "$source_tar.partial" | sha256sum --check --status || die "official rootfs source differs from versions/manifest.json; update its source URL and checksum together"
    mv -f "$source_tar.partial" "$source_tar"
fi
printf '%s  %s\n' "$source_sha_expected" "$source_tar" | sha256sum --check --status || die "official rootfs source differs from versions/manifest.json; update its source URL and checksum together"
if [[ ! -s "$stats" || ! -s "$asset" || "$source_tar" -nt "$asset" ]]; then
    rm -f "$asset_partial" "$stats_partial"
    cargo +"$rust_version" run --release --quiet \
        --manifest-path "$REPO_ROOT/native/crates/rootfs-transcode/Cargo.toml" -- \
        "$source_tar" "$asset_partial" "$stats_partial"
    mv -f "$asset_partial" "$asset"
    mv -f "$stats_partial" "$stats"
fi
require_file "$stats"
asset_sha="$(sha256sum "$asset" | awk '{print $1}')"
source_sha="$(sha256sum "$source_tar" | awk '{print $1}')"
python3 - "$stats" "$asset_dir/rootfs-manifest.json" "$source_url" "$source_sha" "$asset_sha" "$source_tar" "$rootfs_version" <<'PY'
import json
import sys

stats_path, output, source_url, source_sha, asset_sha, source_tar, rootfs_version = sys.argv[1:]
from datetime import datetime, timezone
from pathlib import Path
fetched_at = datetime.fromtimestamp(Path(source_tar).stat().st_mtime, timezone.utc).date().isoformat()
with open(stats_path, encoding="utf-8") as stream:
    stats = json.load(stream)
manifest = {
    "schemaVersion": 1,
    "sourceUrl": source_url,
    "sourceSha256": source_sha,
    "assetSha256": asset_sha,
    "fetchedAt": fetched_at,
    "rootfsVersion": rootfs_version,
    "entryCount": int(stats["entryCount"]),
    "totalBytes": int(stats["totalBytes"]),
    "requiredElfs": ["usr/bin/bash", "usr/lib/ld-linux-aarch64.so.1"],
    "requiredSymlinks": [
        {"name": item[0], "target": item[1]}
        for item in stats.get("topLevelSymlinks", [])
    ],
}
target = Path(output)
body = json.dumps(manifest, ensure_ascii=False, indent=2) + "\n"
if not target.is_file() or target.read_text() != body:
    target.write_text(body)
PY
log "rootfs asset ready: $asset"
