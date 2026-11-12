#!/usr/bin/env bash
set -euo pipefail
repo="/work/$1"
shift
packages=()
for name in "$@"; do packages+=("$repo/$name"); done
repo-add "$repo/spatial.db.tar.gz" "${packages[@]}"
cp --remove-destination "$repo/spatial.db.tar.gz" "$repo/spatial.db"
