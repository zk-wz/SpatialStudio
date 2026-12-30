#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

component="${1:-}"
[[ "$component" == "spatial-runtime" || "$component" == "guest-init" || "$component" == "guest-clients" ]] || \
    die "usage: $0 spatial-runtime|guest-init|guest-clients"

require_file "$ZIG_DIR/zig"
require_command cargo-zigbuild
readelf_bin="$(ndk_bin llvm-readelf)"
out_dir="$REPO_ROOT/SpatialStudio/app/build/nativeBinaries/arm64-v8a"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-bin-asset/guest-bin"
mkdir -p "$out_dir" "$asset_dir"

build_one() {
    local name="$1"
    local staged_name="$2"
    local args=(--target aarch64-unknown-linux-musl --release --locked
        --manifest-path "$REPO_ROOT/native/crates/$name/Cargo.toml")
    if [[ "$name" == "spatial-runtime" ]]; then
        # The inherited seccomp filter must see the same RX span during exec.
        # Only SRT uses this address, not guest-init or guest applications.
        cargo rustc "${args[@]}" --features loader --bin "$name" -- \
            -C linker=rust-lld -C link-self-contained=yes -C relocation-model=static \
            -C link-arg=--image-base=0x4000000000 -C link-arg=-z -C link-arg=max-page-size=65536
    else
        cargo zigbuild "${args[@]}"
    fi
    local built="$CARGO_TARGET_DIR/aarch64-unknown-linux-musl/release/$name"
    require_file "$built"
    local elf_header elf_dynamic
    elf_header=$("$readelf_bin" -h "$built")
    grep -q 'Machine:.*AArch64' <<< "$elf_header" || die "$name is not AArch64"
    elf_dynamic=$("$readelf_bin" -d "$built" 2>/dev/null || true)
    if grep -q NEEDED <<< "$elf_dynamic"; then
        die "$name must be statically linked"
    fi
    cp "$built" "$out_dir/$staged_name"
}

if [[ "$component" == "spatial-runtime" ]]; then
    build_one spatial-runtime libspatial_runtime.so
elif [[ "$component" == "guest-init" ]]; then
    build_one guest-init libspatial_guestinit.so
else
    for name in guest-shm-client guest-window-probe; do
        build_one "$name" "$name"
        cp "$out_dir/$name" "$asset_dir/$name"
    done
fi
log "$component build complete"
