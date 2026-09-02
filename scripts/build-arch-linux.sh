#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
if [[ -f "$TOOLS_DIR/activate-host.sh" ]]; then
    # shellcheck disable=SC1091
    source "$TOOLS_DIR/activate-host.sh"
fi
skip_bootstrap=0
if [[ "${1:-}" == "--skip-bootstrap" ]]; then
    skip_bootstrap=1
    shift
fi
(( $# == 0 )) || die "usage: $0 [--skip-bootstrap]"
if (( skip_bootstrap == 0 )); then
    bash "$REPO_ROOT/scripts/bootstrap-arch-linux.sh"
fi
exec bash "$REPO_ROOT/scripts/build-linux.sh" --skip-bootstrap
