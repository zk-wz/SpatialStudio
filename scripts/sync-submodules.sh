#!/usr/bin/env bash

set -euo pipefail
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
source "$REPO_ROOT/scripts/lib/apply-patch.sh"

git -C "$REPO_ROOT" submodule update --init --checkout -- upstream/smithay

apply_patches_dir "$REPO_ROOT/upstream/smithay" "$REPO_ROOT/upstream/patches/smithay"
echo "Smithay ready; patches applied"
