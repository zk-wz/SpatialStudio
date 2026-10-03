#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$TOOLS_DIR/activate-host.sh"
guest_test_with_proot=false
if (($#)); then
    [[ $# == 1 && $1 == --with-host-proot ]] || die "usage: test-guest-init-linux.sh [--with-host-proot]"
    guest_test_with_proot=true
    require_file "$TOOLS_DIR/host-proot/usr/bin/proot"
fi
case "$(uname -m)" in
    x86_64) guest_test_target=x86_64-unknown-linux-musl; guest_test_zig=x86_64-linux-musl ;;
    aarch64) guest_test_target=aarch64-unknown-linux-musl; guest_test_zig=aarch64-linux-musl ;;
    *) die "unsupported host architecture for guest-init lifecycle tests" ;;
esac
rustup target add --toolchain 1.88.0 "$guest_test_target"
cargo +1.88.0 zigbuild --manifest-path "$REPO_ROOT/native/crates/guest-init/Cargo.toml" --target "$guest_test_target" --release
mkdir -p "$REPO_ROOT/tmp/guest-init-lifecycle"
"$ZIG_DIR/zig" cc -target "$guest_test_zig" -static -O2 \
    "$REPO_ROOT/native/crates/guest-init/tests/control_lifecycle.c" -o "$REPO_ROOT/tmp/guest-init-lifecycle/test"
"$REPO_ROOT/tmp/guest-init-lifecycle/test" "$CARGO_TARGET_DIR/$guest_test_target/release/guest-init" \
    "$REPO_ROOT/tmp/guest-init-lifecycle/test" "$REPO_ROOT/tmp/guest-init-lifecycle"
if "$guest_test_with_proot"; then
    guest_test_launcher="$REPO_ROOT/tmp/guest-init-lifecycle/inside-proot.sh"
    printf '#!/bin/bash\nexec %q --kill-on-exit %q "$@"\n' \
        "$TOOLS_DIR/host-proot/usr/bin/proot" "$CARGO_TARGET_DIR/$guest_test_target/release/guest-init" \
        > "$guest_test_launcher"
    chmod 755 "$guest_test_launcher"
    "$REPO_ROOT/tmp/guest-init-lifecycle/test" "$guest_test_launcher" \
        "$REPO_ROOT/tmp/guest-init-lifecycle/test" "$REPO_ROOT/tmp/guest-init-lifecycle"
fi
