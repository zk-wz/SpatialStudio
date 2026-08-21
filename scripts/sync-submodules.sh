#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

git -C "$REPO_ROOT" submodule update --init --checkout -- \
    upstream/smithay upstream/proot upstream/libandroid-shmem

apply_patch_once() {
    local repo="$1"
    local patch="$2"
    if git -C "$repo" apply --check --reverse "$patch" >/dev/null 2>&1; then
        return 0
    fi
    git -C "$repo" apply --check "$patch"
    git -C "$repo" apply "$patch"
}

for patch in "$REPO_ROOT"/upstream/patches/smithay/*.patch; do
    apply_patch_once "$REPO_ROOT/upstream/smithay" "$patch"
done
log "submodules ready; smithay patches applied"
