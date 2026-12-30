#!/usr/bin/env bash
# Sourced by the host contract runner and the Arch cross build. Compile the same
# Rust archive once; only the explicitly preloaded DSO includes the interposer.
build_libraries() {
    local target=$1 out=$2
    shift 2
    local adapter=native/v4l2-codec archive="$out/rust/$target/release/libv4l2_codec.a"
    cargo rustc --manifest-path native/Cargo.toml --locked --release --lib -p v4l2-codec --target "$target" --target-dir "$out/rust" -- -C relocation-model=pic
    local link=(-Werror -fPIC -shared "$adapter/codec_uapi.c" -Wl,--whole-archive "$archive" -Wl,--no-whole-archive -Wl,--gc-sections,-z,defs -Wl,--version-script="$adapter/exports.map" -pthread -ldl -lm)
    "$@" "${link[@]}" -Wl,-soname,libspatial-v4l2.so.1 -o "$out/libspatial-v4l2.so.1"
    "$@" "$adapter/posix_diagnostic.c" "${link[@]}" -Wl,-soname,libspatial-v4l2-posix.so -o "$out/libspatial-v4l2-posix.so"
}
