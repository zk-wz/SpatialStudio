#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
mkdir -p "$REPO_ROOT/tmp/package-identity-test"
require_file "$ZIG_DIR/zig"
"$ZIG_DIR/zig" cc -std=c11 -Wall -Wextra -Werror \
    "$REPO_ROOT/native/package-service/transaction-id-test.c" \
    -o "$REPO_ROOT/tmp/package-identity-test/test"
"$REPO_ROOT/tmp/package-identity-test/test"
