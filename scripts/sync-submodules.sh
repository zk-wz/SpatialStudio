#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

git -C "$REPO_ROOT" submodule update --init --checkout -- \
    upstream/smithay upstream/proot upstream/libandroid-shmem

apply_patches_dir "$REPO_ROOT/upstream/smithay" "$REPO_ROOT/upstream/patches/smithay"
log "submodules ready; smithay patches applied"
