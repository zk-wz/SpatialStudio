#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

artifact="$DOWNLOADS_DIR/guest-base/guest-base.tar.zst"
manifest="$DOWNLOADS_DIR/guest-base/guest-base-manifest.json"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-base-asset"
rootfs_manifest="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json"
recipe="$REPO_ROOT/scripts/guest-base/build-in-wsl.sh"
if [[ ! -f "$rootfs_manifest" ]]; then
    bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
fi

recipe_sha="$(sha256sum "$recipe" | awk '{print $1}')"
rootfs_sha="$(python3 - "$rootfs_manifest" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as stream:
    print(json.load(stream)["assetSha256"])
PY
)"

guest_base_is_current() {
    [[ -f "$artifact" && -f "$manifest" ]] || return 1
    python3 - "$manifest" "$artifact" "$recipe_sha" "$rootfs_sha" <<'PY'
import hashlib
import json
import sys

manifest_path, artifact_path, recipe_sha, rootfs_sha = sys.argv[1:]
try:
    with open(manifest_path, encoding="utf-8") as stream:
        manifest = json.load(stream)
    with open(artifact_path, "rb") as stream:
        artifact_sha = hashlib.file_digest(stream, "sha256").hexdigest()
except (OSError, ValueError, KeyError):
    raise SystemExit(1)

required_packages = {"archlinux-appstream-data"}
packages = set(manifest.get("packages", []))
current = (
    manifest.get("recipeSha256") == recipe_sha
    and manifest.get("rootfsAssetSha256") == rootfs_sha
    and manifest.get("assetSha256") == artifact_sha
    and required_packages <= packages
)
raise SystemExit(0 if current else 1)
PY
}

if ! guest_base_is_current; then
    log "guest-base cache is stale; rebuilding against the current recipe and rootfs"
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
fi
guest_base_is_current || die "rebuilt guest-base failed recipe/rootfs/package integrity checks"
mkdir -p "$asset_dir"
cp "$artifact" "$asset_dir/guest-base.tar.zst"
cp "$manifest" "$asset_dir/guest-base-manifest.json"
log "guest-base ready"
