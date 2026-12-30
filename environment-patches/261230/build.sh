#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/lib/build-inputs.sh
recipe=environment-patches/261230
version=$(build_input upstream.mesa.version)
archive=downloads/mesa/mesa-$version.tar.xz
driver=downloads/mesa-artifacts/gpu-mesa.tar.zst
printf '%s  %s\n' "$(build_input upstream.mesa.sha256)" "$archive" \
    "$(build_input upstream.mesa.artifactSha256)" "$driver" | sha256sum -c -
mkdir -p "$recipe/workspace"
payload=$(mktemp -d "$recipe/workspace/payload.XXXXXXXX")
trap 'rm -rf "$payload"' EXIT
install -m644 "$driver" "$recipe/steps.py" "$recipe/gpu-provision.json" "$payload/"
mkdir "$payload/licenses"
tar -xOf "$archive" "mesa-$version/docs/license.rst" > "$payload/licenses/Mesa.rst"
python3 scripts/initial-software/prepare.py --build-only --version 261230 --payload "$payload" "$@"
