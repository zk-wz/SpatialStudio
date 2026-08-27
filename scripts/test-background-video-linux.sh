#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SKIP_BUILD=0
ARGS=()

while (($#)); do
  case "$1" in
    --skip-build)
      SKIP_BUILD=1
      shift
      ;;
    --validate-only)
      SKIP_BUILD=1
      ARGS+=("--validate-only")
      shift
      ;;
    *)
      ARGS+=("$1")
      shift
      ;;
  esac
done

if ((SKIP_BUILD == 0)); then
  "$REPO_DIR/scripts/build-linux.sh" --skip-bootstrap
fi

if [[ -f "$REPO_DIR/tools/activate-host.sh" ]]; then
  # shellcheck disable=SC1091
  source "$REPO_DIR/tools/activate-host.sh"
fi
exec python3 "$REPO_DIR/scripts/background_video_gate.py" "${ARGS[@]}"
