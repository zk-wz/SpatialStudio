#!/usr/bin/env bash
# Locked source input for Mesa maintenance and actual-source host regressions.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$REPO_ROOT/scripts/lib/build-inputs.sh"
mesa_version="$(build_input upstream.mesa.version)"
mesa_source="$DOWNLOADS_DIR/mesa/mesa-$mesa_version.tar.xz"
download_file "$(build_input upstream.mesa.source)" "$mesa_source" "$(build_input upstream.mesa.sha256)"
