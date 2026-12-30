#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ! -f /.dockerenv ]]; then
    exec ./sbk exec bash scripts/test-package-pages-linux.sh
fi
[[ $EUID != 0 ]] || { echo 'Run in the non-root Arch build worker' >&2; exit 2; }
ulimit -c 0
source scripts/lib/linux-common.sh
mkdir -p "$TMPDIR"
work=$(mktemp -d "$TMPDIR/package-pages.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
export PACKAGE_FIXTURE="$work" PACKAGE_CORPUS="$work/json-corpus.txt"
python3 scripts/test_package_requests.py "$PACKAGE_CORPUS"
python3 scripts/test_package_pages.py prepare "$work"
mkdir "$work/host-writer-db"
cp -R /var/lib/pacman/local "$work/host-writer-db/"
# libalpm commits change process-wide cwd and the lock inspection scans same-UID
# child descriptors. Don't overlap them with other tests spawning pacman-conf.
cargo test --locked --manifest-path native/Cargo.toml -p package-service --features service -- --include-ignored --test-threads=1
python3 scripts/test_package_pages.py verify "$work"
