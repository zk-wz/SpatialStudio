#!/usr/bin/env bash
set -euo pipefail
appcenter_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
exec "$appcenter_root/ArtifactStore/scripts/artifact-store.sh" sync "$@"
