#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
recipe=environment-patches/270101
mkdir -p "$recipe/workspace"
stage="$(mktemp -d "$recipe/workspace/build.XXXXXXXX")"
trap 'rm -rf "$stage"' EXIT
mkdir "$stage/payload"
python3 -B "$recipe/fonts.py" "$stage/desktop"
python3 -B "$recipe/fontconfig.py" "$stage/desktop/52-spatialstudio-common.conf"
tar --sort=name --owner=0 --group=0 --numeric-owner --mtime=@0 --mode='u+rwX,go+rX' \
    -I 'zstd -T2 -7' -cf "$stage/payload/desktop.tar.zst" -C "$stage" desktop
install -m644 "$recipe/steps.py" "$stage/payload/"
python3 -B scripts/initial-software/prepare.py --build-only --version 270101 --payload "$stage/payload" "$@"
