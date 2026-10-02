#!/usr/bin/env bash
set -euo pipefail
ulimit -c 0
REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
gcc -O2 -std=c11 -Wall -Wextra \
    "$REPO/native/package-service/package-pages-test.c" -lalpm \
    -o "$REPO/tmp/package-pages-test/test"
"$REPO/tmp/package-pages-test/test" \
    "$REPO/tmp/package-pages-test/root/" "$REPO/tmp/package-pages-test/db/" "$REPO/tmp/package-pages-test/db-empty/" \
    > "$REPO/tmp/package-pages-test/pages.jsonl"
