#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SKIP_BUILD=0
VALIDATE_ONLY=0
PS_ARGS=()

while (($#)); do
  case "$1" in
    --skip-build)
      SKIP_BUILD=1
      shift
      ;;
    --validate-only)
      SKIP_BUILD=1
      VALIDATE_ONLY=1
      shift
      ;;
    --)
      shift
      PS_ARGS+=("$@")
      break
      ;;
    *)
      PS_ARGS+=("$1")
      shift
      ;;
  esac
done

if ((SKIP_BUILD == 0)); then
  "$REPO_DIR/scripts/build-linux.sh" --skip-bootstrap
fi

POWERSHELL_BIN="$(command -v powershell.exe || true)"
if [[ -z "$POWERSHELL_BIN" ]]; then
  printf '%s\n' 'powershell.exe not found; Windows PowerShell is required for the current ADB device scripts.' >&2
  exit 1
fi

SCRIPT_WIN="$(wslpath -w "$REPO_DIR/scripts/bench-video-playback.ps1")"
if ((VALIDATE_ONLY == 1)); then
  PS_ARGS+=("-ValidateOnly")
fi

"$POWERSHELL_BIN" -NoProfile -ExecutionPolicy Bypass -File "$SCRIPT_WIN" "${PS_ARGS[@]}"
