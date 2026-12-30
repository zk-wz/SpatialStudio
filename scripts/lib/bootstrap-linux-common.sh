# Shared WSL/Linux host bootstrap steps. Callers must already source
# scripts/lib/linux-common.sh and have set -euo pipefail.

ZIG_VERSION="$(build_input tools.linux.zig.version)"
ZIG_SHA256="$(build_input tools.linux.zig.sha256)"
RUST_VERSION=$RUSTUP_TOOLCHAIN

bootstrap_validate_android_sdk() {
    [[ -n "${ANDROID_SDK_ROOT:-}" && -d "$ANDROID_SDK_ROOT" ]] || \
        die "configure an existing global Android SDK with ANDROID_SDK_ROOT or [toolchain].android_sdk"

    local missing=()
    local aapt2 found_build_tools=0
    [[ -f "$ANDROID_SDK_ROOT/platforms/android-36/android.jar" ]] || \
        missing+=("platforms/android-36")
    for aapt2 in "$ANDROID_SDK_ROOT"/build-tools/*/aapt2; do
        if [[ -x "$aapt2" ]]; then
            found_build_tools=1
            break
        fi
    done
    if (( found_build_tools == 0 )); then
        missing+=("build-tools/36.1.0")
    fi
    if [[ ! -f "$ANDROID_NDK_HOME/source.properties" || \
          ! -x "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]]; then
        missing+=("ndk/$(build_input android.ndk)")
    fi
    if (( ${#missing[@]} )); then
        local package
        for package in "${missing[@]}"; do
            log "Missing global Android SDK package: $package"
            log "Install with: android --sdk=\"$ANDROID_SDK_ROOT\" sdk install \"$package\""
        done
        die "install the missing global SDK packages (or configure an existing global NDK with [toolchain].android_ndk)"
    fi
    write_local_properties
}

bootstrap_prepare_rust() {
    if ! rustup toolchain list | grep -Fq "$RUST_VERSION-"; then
        rustup toolchain install "$RUST_VERSION" --profile minimal
    fi
    for rust_target in aarch64-linux-android aarch64-unknown-linux-musl aarch64-unknown-linux-gnu; do
        if ! rustup target list --toolchain "$RUST_VERSION" --installed | grep -qx "$rust_target"; then
            rustup target add --toolchain "$RUST_VERSION" "$rust_target"
        fi
    done
    if ! rustup component list --toolchain "$RUST_VERSION" --installed | grep -q '^rustfmt-'; then
        rustup component add --toolchain "$RUST_VERSION" rustfmt
    fi

    if ! command -v cargo-ndk >/dev/null 2>&1; then
        cargo +"$RUST_VERSION" install cargo-ndk --version "$(build_input rust.cargoNdk)" --locked
    fi
    if ! command -v cargo-zigbuild >/dev/null 2>&1; then
        cargo +"$RUST_VERSION" install cargo-zigbuild --version "$(build_input tools.cargoZigbuild)" --locked
    fi
}

bootstrap_prepare_zig() {
    command -v zig >/dev/null 2>&1 && return 0

    local zig_tar="$DOWNLOADS_DIR/tools/zig-x86_64-linux-${ZIG_VERSION}.tar.xz"
    download_file "$(build_input tools.linux.zig.url)" "$zig_tar" "$ZIG_SHA256"
    local zig_home="${XDG_DATA_HOME:-$HOME/.local/share}/zig/$ZIG_VERSION"
    if [[ ! -x "$zig_home/zig" ]]; then
        local zig_stage="$DOWNLOADS_DIR/tools/zig-linux-stage"
        rm -rf "$zig_stage"
        mkdir -p "$zig_stage" "$zig_home"
        tar -xf "$zig_tar" -C "$zig_stage"
        cp -a "$zig_stage/zig-x86_64-linux-$ZIG_VERSION/." "$zig_home/"
    fi
    mkdir -p "$ZIG_DIR"
    ln -s "$zig_home/zig" "$ZIG_DIR/zig"
}
