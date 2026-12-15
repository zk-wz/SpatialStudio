#!/usr/bin/env bash
# Prepare a pinned registry source and reviewed patches; never edit Cargo cache.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$REPO_ROOT/scripts/lib/apply-patch.sh"
mapfile -t usvg_lock < <(python3 - "$REPO_ROOT/versions/manifest.json" <<'PY'
import json, sys
m = json.load(open(sys.argv[1]))['upstream']['usvg']
for key in ('version', 'url', 'sha256'):
    print(m[key])
for patch in m['patches']:
    print(patch['file'])
    print(patch['sha256'])
PY
)
(( ${#usvg_lock[@]} >= 5 )) || die "usvg source lock missing"
archive="$DOWNLOADS_DIR/usvg/usvg-${usvg_lock[0]}.crate"
mkdir -p "$(dirname "$archive")" "$REPO_ROOT/upstream/build"
download_file "${usvg_lock[1]}" "$archive" "${usvg_lock[2]}"
for (( i=3; i<${#usvg_lock[@]}; i+=2 )); do
    require_file "$REPO_ROOT/${usvg_lock[i]}"
    printf '%s  %s\n' "${usvg_lock[i+1]}" "$REPO_ROOT/${usvg_lock[i]}" | sha256sum -c -
done
usvg_tree="$REPO_ROOT/upstream/build/usvg-${usvg_lock[0]}"
# Re-extract the verified archive, so source changes cannot bypass the patch gate.
python3 - "$archive" "$usvg_tree" <<'PY'
from pathlib import Path
import shutil, sys, tarfile
archive, target = Path(sys.argv[1]), Path(sys.argv[2])
if target.exists():
    shutil.rmtree(target)
with tarfile.open(archive) as source:
    source.extractall(target.parent, filter='data')
assert (target / 'Cargo.toml').is_file()
PY
for (( i=3; i<${#usvg_lock[@]}; i+=2 )); do
    apply_patch_once "$usvg_tree" "$REPO_ROOT/${usvg_lock[i]}"
done
