# Shared WSL/Linux host bootstrap steps. Callers must already source
# scripts/lib/linux-common.sh and have set -euo pipefail.

source "$REPO_ROOT/scripts/lib/build-inputs.sh"
ZIG_VERSION="$(build_input tools.linux.zig.version)"
ZIG_SHA256="$(build_input tools.linux.zig.sha256)"
ARCH_BOOTSTRAP_SHA256="$(build_input tools.linux.archBootstrap.sha256)"
ARCH_HOST_SNAPSHOT="$(build_input tools.linux.archBootstrap.repositorySnapshot)"
ARCH_ARM_KEY_SHA256="$(build_input tools.linux.archArmKeyring.sha256)"
RUST_VERSION="$(build_input rust.toolchain)"
# Keep x86_64 loader text and rodata close on current Binutils, including probes.
HOST_PROOT_LOADER_LDFLAGS='-static -nostdlib -Wl,--build-id=none,--section-start=.text=0x600000000000,--section-start=.rodata=0x600000001000,--rosegment,-z,noexecstack'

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
        missing+=("ndk/29.0.13599879")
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
    for rust_target in aarch64-linux-android aarch64-unknown-linux-musl; do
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

bootstrap_prepare_arch_build_domain() {
    arch_tar="$DOWNLOADS_DIR/arch-host/archlinux-bootstrap-x86_64.tar.zst"
    if ! command -v pacman >/dev/null 2>&1 && [[ ! -x "$TOOLS_DIR/arch-host/usr/bin/pacman" ]]; then
        download_file \
            "$(build_input tools.linux.archBootstrap.url)" \
            "$arch_tar" "$ARCH_BOOTSTRAP_SHA256"
        mkdir -p "$TOOLS_DIR/arch-host"
        # The archive contains a read-only generated CA hash directory before its
        # entries. Skip it and bind the WSL host CA directory in run-arch-linux.sh.
        tar --zstd --strip-components=1 --no-same-owner \
            --exclude='root.x86_64/etc/ca-certificates/extracted/cadir' \
            -xf "$arch_tar" -C "$TOOLS_DIR/arch-host"
    fi

    if ! command -v pacman >/dev/null 2>&1; then
        # Both PRoot and the native namespace runner use this project mountpoint.
        mkdir -p "$TOOLS_DIR/arch-host/work"
        # Pin only the isolated x86_64 host; Arch reuses its global tools.
        cat > "$TOOLS_DIR/arch-host/etc/pacman.d/mirrorlist" <<EOF
Server = https://archive.archlinux.org/repos/$ARCH_HOST_SNAPSHOT/\$repo/os/\$arch
EOF
        pacman_conf="$TOOLS_DIR/arch-host/etc/pacman.conf"
        sed -i \
            -e 's/^ParallelDownloads = .*/ParallelDownloads = 2/' \
            -e 's/^DownloadUser = .*/DownloadUser = root/' \
            "$pacman_conf"
        # Keep downloader sandbox directives inside [options] under PRoot.
        sed -i \
            -e '/^DisableSandbox$/d' \
            -e '/^DisableDownloadTimeout$/d' \
            -e '/^DownloadUser = /a DisableSandbox' \
            "$pacman_conf"
    fi

    # GnuPG agent sockets cannot be created reliably from inside an unprivileged
    # host PRoot. Initialize the disposable host pacman keyring with WSL's GnuPG;
    # package verification inside Arch still uses SigLevel=Required.
    keyring_source="$TOOLS_DIR/arch-host/usr/share/pacman/keyrings"
    if command -v pacman >/dev/null 2>&1; then
        keyring_source=/usr/share/pacman/keyrings
    fi
    key_dir="$TOOLS_DIR/arch-host/etc/pacman.d/gnupg"
    if ! gpg --homedir "$key_dir" --batch --list-secret-keys >/dev/null 2>&1; then
        rm -rf "$key_dir"
        mkdir -m 700 -p "$key_dir"
        gpg --homedir "$key_dir" --batch --pinentry-mode loopback --passphrase '' \
            --quick-generate-key \
            'SpatialStudio Host Pacman Key <build@spatialstudio.invalid>' \
            rsa2048 sign 0 >/dev/null 2>&1
        gpg --homedir "$key_dir" --batch --import \
            "$keyring_source/archlinux.gpg" \
            >/dev/null 2>&1
        while IFS=: read -r key_id _; do
            [[ -n "$key_id" && "${key_id:0:1}" != '#' ]] || continue
            gpg --homedir "$key_dir" --batch --yes --pinentry-mode loopback \
                --passphrase '' --quick-lsign-key "$key_id" >/dev/null 2>&1
        done < "$keyring_source/archlinux-trusted"
        gpg --homedir "$key_dir" --batch --import-ownertrust \
            "$keyring_source/archlinux-trusted" \
            >/dev/null 2>&1

        arm_key="$REPO_ROOT/$(build_input tools.linux.archArmKeyring.file)"
        require_file "$arm_key"
        printf '%s  %s\n' "$ARCH_ARM_KEY_SHA256" "$arm_key" | sha256sum --check --status || die "tracked Arch ARM public key differs from versions/manifest.json"
        gpg --homedir "$key_dir" --batch --import "$arm_key" >/dev/null 2>&1
        gpg --homedir "$key_dir" --batch --yes --pinentry-mode loopback \
            --passphrase '' --quick-lsign-key \
            68B3537F39A313B3E574D06777193F152BDBE6A6 >/dev/null 2>&1
        touch "$key_dir/pubring.gpg" "$key_dir/secring.gpg"
        chmod 644 "$key_dir/pubring.gpg" "$key_dir/trustdb.gpg"
        chmod 600 "$key_dir/secring.gpg"
    fi
}
