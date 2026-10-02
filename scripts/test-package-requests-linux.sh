#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
mkdir -p "$REPO_ROOT/tmp/package-request-test"
require_file "$ZIG_DIR/zig"
"$ZIG_DIR/zig" cc -std=c11 -Wall -Wextra -Werror \
    "$REPO_ROOT/native/package-service/request-frame-test.c" \
    -o "$REPO_ROOT/tmp/package-request-test/test"
"$REPO_ROOT/tmp/package-request-test/test"
"$ZIG_DIR/zig" cc -std=c11 -Wall -Wextra -Werror \
    "$REPO_ROOT/native/package-service/package-request-test.c" \
    -o "$REPO_ROOT/tmp/package-request-test/json-test"
python3 "$REPO_ROOT/scripts/test_package_requests.py"
"$REPO_ROOT/tmp/package-request-test/json-test" "$REPO_ROOT/tmp/package-request-test/json-corpus.txt"
