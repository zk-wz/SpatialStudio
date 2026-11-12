#!/usr/bin/env bash
set -euo pipefail
repo="/work/$1"
repo-add "$repo/spatial.db.tar.gz" "$repo"/*.pkg.tar.xz
