#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
case "$(uname -m)" in
    x86_64) guest_test_target=x86_64-unknown-linux-musl; guest_test_zig=x86_64-linux-musl ;;
    aarch64) guest_test_target=aarch64-unknown-linux-musl; guest_test_zig=aarch64-linux-musl ;;
    *) die "unsupported host architecture for guest-init lifecycle tests" ;;
esac
if ! rustup target list --installed | grep -qx "$guest_test_target"; then
    rustup target add "$guest_test_target"
fi
cargo zigbuild --locked --manifest-path "$REPO_ROOT/native/crates/guest-init/Cargo.toml" --target "$guest_test_target" --release
mkdir -p "$REPO_ROOT/tmp/guest-init-lifecycle"
"$ZIG_DIR/zig" cc -target "$guest_test_zig" -static -O2 \
    "$REPO_ROOT/native/crates/guest-init/tests/control_lifecycle.c" -o "$REPO_ROOT/tmp/guest-init-lifecycle/test"
"$REPO_ROOT/tmp/guest-init-lifecycle/test" "$CARGO_TARGET_DIR/$guest_test_target/release/guest-init" \
    "$REPO_ROOT/tmp/guest-init-lifecycle/test" "$REPO_ROOT/tmp/guest-init-lifecycle"
