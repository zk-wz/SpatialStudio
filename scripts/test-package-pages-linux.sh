#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/test_package_pages.py" prepare
bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/test-package-pages-in-wsl.sh
python3 "$REPO_ROOT/scripts/test_package_pages.py" verify
