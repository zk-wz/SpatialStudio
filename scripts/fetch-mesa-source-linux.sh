#!/usr/bin/env bash
# Locked source input for Mesa maintenance and actual-source host regressions.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
mesa_version="$(build_input upstream.mesa.version)"
mesa_source="$DOWNLOADS_DIR/mesa/mesa-$mesa_version.tar.xz"
mesa_url="$(build_input upstream.mesa.source)"
mesa_sha256="$(build_input upstream.mesa.sha256)"
[[ "$mesa_sha256" =~ ^[0-9a-f]{64}$ ]] || die "invalid Mesa source digest"
download_file "$mesa_url" "$mesa_source" "$mesa_sha256"
