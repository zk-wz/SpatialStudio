#!/usr/bin/env bash
# All fixtures, including the writable copy of the native database, are disposable.
set -euo pipefail
[[ -f /.dockerenv && $EUID != 0 ]] || { echo 'Use scripts/test-package-pages-linux.sh' >&2; exit 2; }
ulimit -c 0
work=$(mktemp -d /tmp/package-pages.XXXXXXXX)
trap 'rm -rf -- "$work"' EXIT
cd "$(dirname "$0")/../.."
python3 scripts/test_package_pages.py prepare "$work"
compile() {
    local name=$1
    gcc -O2 -std=c11 -Wall -Wextra -pthread "native/package-service/$name-test.c" -lalpm -larchive -o "$work/$name"
}
compile package-pages
"$work/package-pages" "$work/root/" "$work/db/" "$work/db-empty/" > "$work/pages.jsonl"
compile database-state
"$work/database-state" "$work/root/" "$work/db-external/" >> "$work/pages.jsonl"
compile local-desc
"$work/local-desc" | tee "$work/desc-report.txt"
compile local-integrity
mkdir -p "$work/integrity-root" "$work/integrity-db/local/sample-1.0-1" "$work/host-writer-db"
printf '9\n' > "$work/integrity-db/local/ALPM_DB_VERSION"
cp -R /var/lib/pacman/local "$work/host-writer-db/"
"$work/local-integrity" "$work/integrity-root/" "$work/integrity-db/" "$work/host-writer-db/" | tee "$work/integrity-report.txt"
compile request-service
"$work/request-service" "$work/request-control.sock" | tee "$work/request-service-report.txt"
python3 scripts/test_package_pages.py verify "$work"
