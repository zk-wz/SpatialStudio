#!/usr/bin/env bash
set -euo pipefail
ulimit -c 0
REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
source "$REPO/scripts/lib/arch-build-common.sh"
gcc -O2 -std=c11 -Wall -Wextra \
    "$REPO/native/package-service/package-pages-test.c" -lalpm \
    -o "$REPO/tmp/package-pages-test/test"
"$REPO/tmp/package-pages-test/test" \
    "$REPO/tmp/package-pages-test/root/" "$REPO/tmp/package-pages-test/db/" "$REPO/tmp/package-pages-test/db-empty/" \
    > "$REPO/tmp/package-pages-test/pages.jsonl"
gcc -O2 -std=c11 -Wall -Wextra \
    "$REPO/native/package-service/database-state-test.c" -lalpm \
    -o "$REPO/tmp/package-pages-test/database-state-test"
"$REPO/tmp/package-pages-test/database-state-test" \
    "$REPO/tmp/package-pages-test/root/" "$REPO/tmp/package-pages-test/db-external/" \
    >> "$REPO/tmp/package-pages-test/pages.jsonl"
gcc -O2 -std=c11 -Wall -Wextra \
    "$REPO/native/package-service/request-service-test.c" -lalpm \
    -o "$REPO/tmp/package-pages-test/request-service-test"
gcc -O2 -std=c11 -Wall -Wextra "$REPO/native/package-service/local-desc-test.c" -o "$REPO/tmp/package-pages-test/desc-test" > "$REPO/tmp/package-pages-test/desc-report.txt"
cat "$REPO/tmp/package-pages-test/desc-report.txt"
"$REPO/tmp/package-pages-test/desc-test" > "$REPO/tmp/package-pages-test/desc-report.txt"
cat "$REPO/tmp/package-pages-test/desc-report.txt"
mkdir -p "$REPO/tmp/package-pages-test/integrity-root" "$REPO/tmp/package-pages-test/integrity-db/local/sample-1.0-1"
printf '9\n' > "$REPO/tmp/package-pages-test/integrity-db/local/ALPM_DB_VERSION"
gcc -O2 -std=c11 -Wall -Wextra "$REPO/native/package-service/local-integrity-test.c" -lalpm -o "$REPO/tmp/package-pages-test/integrity-test"
writer_db="$REPO/tmp/package-pages-test/host-writer-db"
rm -rf "$writer_db"
mkdir -p "$writer_db"
cp -a /var/lib/pacman/local "$writer_db/"
"$REPO/tmp/package-pages-test/integrity-test" "$REPO/tmp/package-pages-test/integrity-root/" "$REPO/tmp/package-pages-test/integrity-db/" "$writer_db/" > "$REPO/tmp/package-pages-test/integrity-report.txt"
cat "$REPO/tmp/package-pages-test/integrity-report.txt"
