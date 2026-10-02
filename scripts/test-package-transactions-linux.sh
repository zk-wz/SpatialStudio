#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -f "$REPO_DIR/tools/activate-host.sh" ]]; then
  # shellcheck disable=SC1091
  source "$REPO_DIR/tools/activate-host.sh"
fi
exec python3 "$REPO_DIR/scripts/package_transaction_gate.py" "$@"
