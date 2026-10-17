# Shared WSL/Linux host bootstrap steps. Callers must already source
# scripts/lib/linux-common.sh and have set -euo pipefail.

ZIG_VERSION="0.16.0"
ZIG_SHA256="70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00"
ARCH_BOOTSTRAP_SHA256="9600cef264af08899eff8f8b9bb2dd141c748a0038b651256d335e489a8dd2f6"
ARCH_HOST_SNAPSHOT="2026/08/20"
ARCH_ARM_KEY_SHA256="6ce771e853f04a38a5b533cb33e61f877b9b06b58b6db051eb8a15d737a2332f"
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
    if ! rustup toolchain list | grep -q '^1\.88\.0-'; then
        rustup toolchain install 1.88.0 --profile minimal
    fi
    for rust_target in aarch64-linux-android aarch64-unknown-linux-musl; do
        if ! rustup target list --toolchain 1.88.0 --installed | grep -qx "$rust_target"; then
            rustup target add --toolchain 1.88.0 "$rust_target"
        fi
    done
    if ! rustup component list --toolchain 1.88.0 --installed | grep -q '^rustfmt-'; then
        rustup component add --toolchain 1.88.0 rustfmt
    fi

    if ! command -v cargo-ndk >/dev/null 2>&1; then
        cargo +1.88.0 install cargo-ndk --version 4.1.2 --locked
    fi
    if ! command -v cargo-zigbuild >/dev/null 2>&1; then
        cargo +1.88.0 install cargo-zigbuild --version 0.23.0 --locked
    fi
}

bootstrap_prepare_zig() {
    command -v zig >/dev/null 2>&1 && return 0

    local zig_tar="$DOWNLOADS_DIR/tools/zig-x86_64-linux-${ZIG_VERSION}.tar.xz"
    download_file "https://ziglang.org/download/$ZIG_VERSION/zig-x86_64-linux-$ZIG_VERSION.tar.xz" "$zig_tar" "$ZIG_SHA256"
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
            "https://archive.archlinux.org/iso/2026.08.01/archlinux-bootstrap-2026.08.01-x86_64.tar.zst" \
            "$arch_tar" "$ARCH_BOOTSTRAP_SHA256"
        mkdir -p "$TOOLS_DIR/arch-host"
        # The archive contains a read-only generated CA hash directory before its
        # entries. Skip it and bind the WSL host CA directory in run-arch-linux.sh.
        tar --zstd --strip-components=1 --no-same-owner \
            --exclude='root.x86_64/etc/ca-certificates/extracted/cadir' \
            -xf "$arch_tar" -C "$TOOLS_DIR/arch-host"
    fi

    if ! command -v pacman >/dev/null 2>&1; then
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

        arm_key="$DOWNLOADS_DIR/arch-host/archlinuxarm.gpg"
        download_file \
            "https://raw.githubusercontent.com/archlinuxarm/PKGBUILDs/master/core/archlinuxarm-keyring/archlinuxarm.gpg" \
            "$arm_key" "$ARCH_ARM_KEY_SHA256"
        gpg --homedir "$key_dir" --batch --import "$arm_key" >/dev/null 2>&1
        gpg --homedir "$key_dir" --batch --yes --pinentry-mode loopback \
            --passphrase '' --quick-lsign-key \
            68B3537F39A313B3E574D06777193F152BDBE6A6 >/dev/null 2>&1
        touch "$key_dir/pubring.gpg" "$key_dir/secring.gpg"
        chmod 644 "$key_dir/pubring.gpg" "$key_dir/trustdb.gpg"
        chmod 600 "$key_dir/secring.gpg"
    fi
}
