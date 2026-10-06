#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$SCRIPT_DIR/lib/linux-common.sh"
exec python3 "$SCRIPT_DIR/push_test_cases.py" "$@"
