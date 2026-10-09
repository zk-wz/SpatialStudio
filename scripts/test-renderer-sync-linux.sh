#!/usr/bin/env bash
# Test the production synchronization calls without Android EGL dependencies.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
work_dir="$REPO_ROOT/tmp/renderer-sync-host-tests"
mkdir -p "$work_dir/src"
python3 - "$REPO_ROOT" "$work_dir" <<'PY'
import sys, tomllib
from pathlib import Path
root, work = map(Path, sys.argv[1:])
lock = tomllib.loads((root / 'native/Cargo.lock').read_text())
version = next(p['version'] for p in lock['package'] if p['name'] == 'libc')
(work / 'Cargo.toml').write_text('[package]\nname="renderer-sync-host-tests"\nversion="0.1.0"\nedition="2021"\n[workspace]\n[dependencies]\nlibc="=' + version + '"\n')
(work / 'src/lib.rs').write_text('#[path="../../../native/crates/host-renderer/src/sync_wait.rs"]\nmod sync_wait;\n')
PY
cargo +1.88.0 test --offline --manifest-path "$work_dir/Cargo.toml" -- --nocapture
