#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/test_package_pages.py" prepare
bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/test-package-pages-in-wsl.sh
# Read-only socket integration needs actual credentials: PRoot -0 rewrites
# SO_PEERCRED to fake root while /proc/self/status retains the host UID.
if command -v pacman >/dev/null 2>&1; then
    "$REPO_ROOT/tmp/package-pages-test/request-service-test" \
        "$REPO_ROOT/tmp/package-pages-test/request-control.sock" \
        > "$REPO_ROOT/tmp/package-pages-test/request-service-report.txt"
else
    "$TOOLS_DIR/host-proot/usr/bin/proot" -r "$TOOLS_DIR/arch-host" \
        -b /proc -b "$REPO_ROOT:/work" -w /work \
        /work/tmp/package-pages-test/request-service-test \
        /work/tmp/package-pages-test/request-control.sock \
        > "$REPO_ROOT/tmp/package-pages-test/request-service-report.txt"
fi
cat "$REPO_ROOT/tmp/package-pages-test/request-service-report.txt"
python3 "$REPO_ROOT/scripts/test_package_pages.py" verify
