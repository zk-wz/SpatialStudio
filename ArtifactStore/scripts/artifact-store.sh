#!/usr/bin/env bash
set -euo pipefail
artifact_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$artifact_root"
export PYTHONDONTWRITEBYTECODE=1
exec /usr/bin/python3 ArtifactStore/scripts/artifact_store.py "$@"
