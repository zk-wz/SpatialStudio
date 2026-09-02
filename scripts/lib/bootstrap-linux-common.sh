# Shared WSL/Linux host bootstrap steps. Callers must already source
# scripts/lib/linux-common.sh and have set -euo pipefail.

ANDROID_CLI_REV="16111833"
ANDROID_CLI_SHA256="0877a1d048fe4a24efe2eff536ca4223f7adeb58648bb81909d33c446918cfa8"
ZIG_VERSION="0.16.0"
ZIG_SHA256="70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00"
ARCH_BOOTSTRAP_SHA256="9600cef264af08899eff8f8b9bb2dd141c748a0038b651256d335e489a8dd2f6"
ARCH_HOST_SNAPSHOT="2026/08/20"
ARCH_ARM_KEY_SHA256="6ce771e853f04a38a5b533cb33e61f877b9b06b58b6db051eb8a15d737a2332f"

bootstrap_prepare_android_sdk() {
    android_zip="$DOWNLOADS_DIR/android/commandlinetools-linux-${ANDROID_CLI_REV}_latest.zip"
    download_file \
        "https://dl.google.com/android/repository/commandlinetools-linux-${ANDROID_CLI_REV}_latest.zip" \
        "$android_zip" "$ANDROID_CLI_SHA256"
    if [[ ! -x "$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager" ]]; then
        stage="$DOWNLOADS_DIR/android/cmdline-tools-stage"
        rm -rf "$stage"
        mkdir -p "$stage" "$ANDROID_SDK_ROOT/cmdline-tools/latest"
        unzip -q "$android_zip" -d "$stage"
        cp -a "$stage/cmdline-tools/." "$ANDROID_SDK_ROOT/cmdline-tools/latest/"
    fi

    android_cli="$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/android"
    # Keep the self-extracting CLI and its analytics state under the repository.
    # Explicitly remove the legacy variable because current AGP rejects having it
    # set alongside ANDROID_USER_HOME.
    env -u ANDROID_SDK_HOME ANDROID_USER_HOME="$ANDROID_USER_HOME" \
        "$android_cli" --no-metrics --sdk="$ANDROID_SDK_ROOT" sdk install \
        "platform-tools" \
        "platforms/android-36" \
        "build-tools/35.0.0" \
        "build-tools/36.0.0" \
        "ndk/29.0.13599879"
    write_local_properties
}

bootstrap_prepare_rust() {
    mkdir -p "$CARGO_HOME" "$RUSTUP_HOME"
    mkdir -p "$CARGO_HOME/bin"
    if [[ ! -x "$CARGO_HOME/bin/rustup" ]]; then
        rustup_source="$(command -v rustup)"
        cp "$rustup_source" "$CARGO_HOME/bin/rustup"
    fi
    for proxy in cargo rustc rustdoc rustfmt cargo-fmt clippy-driver cargo-clippy; do
        ln -sfn rustup "$CARGO_HOME/bin/$proxy"
    done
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

    if ! cargo +1.88.0 ndk --version 2>/dev/null | grep -q '^cargo-ndk 4\.1\.2$'; then
        cargo +1.88.0 install cargo-ndk --version 4.1.2 --locked --force
    fi
    if ! "$CARGO_HOME/bin/cargo-zigbuild" --version 2>/dev/null | grep -q 'cargo-zigbuild 0.23.0'; then
        cargo +1.88.0 install cargo-zigbuild --version 0.23.0 --locked --force
    fi
}

bootstrap_prepare_zig_and_meson() {
    zig_tar="$DOWNLOADS_DIR/tools/zig-x86_64-linux-${ZIG_VERSION}.tar.xz"
    download_file "https://ziglang.org/download/$ZIG_VERSION/zig-x86_64-linux-$ZIG_VERSION.tar.xz" "$zig_tar" "$ZIG_SHA256"
    if [[ ! -x "$ZIG_DIR/zig" ]]; then
        zig_stage="$DOWNLOADS_DIR/tools/zig-linux-stage"
        rm -rf "$zig_stage" "$ZIG_DIR"
        mkdir -p "$zig_stage" "$ZIG_DIR"
        tar -xf "$zig_tar" -C "$zig_stage"
        cp -a "$zig_stage/zig-x86_64-linux-$ZIG_VERSION/." "$ZIG_DIR/"
    fi

    if [[ ! -x "$MESON_VENV/bin/meson" ]]; then
        python3 -m venv "$MESON_VENV"
        "$MESON_VENV/bin/pip" install 'meson==1.8.3' 'ninja==1.13.0'
    fi
}

bootstrap_prepare_arch_build_domain() {
    arch_tar="$DOWNLOADS_DIR/arch-host/archlinux-bootstrap-x86_64.tar.zst"
    download_file \
        "https://archive.archlinux.org/iso/2026.08.01/archlinux-bootstrap-2026.08.01-x86_64.tar.zst" \
        "$arch_tar" "$ARCH_BOOTSTRAP_SHA256"
    if [[ ! -x "$TOOLS_DIR/arch-host/usr/bin/pacman" ]]; then
        mkdir -p "$TOOLS_DIR/arch-host"
        # The archive contains a read-only generated CA hash directory before its
        # entries. Skip it and bind the WSL host CA directory in run-arch-linux.sh.
        tar --zstd --strip-components=1 --no-same-owner \
            --exclude='root.x86_64/etc/ca-certificates/extracted/cadir' \
            -xf "$arch_tar" -C "$TOOLS_DIR/arch-host"
    fi

    # Pin the x86_64 build host so rolling Arch updates cannot silently change the
    # compiler/scanner versions. The ARM package repository remains signature-
    # checked by the existing Mesa sysroot recipe.
    cat > "$TOOLS_DIR/arch-host/etc/pacman.d/mirrorlist" <<EOF
Server = https://archive.archlinux.org/repos/$ARCH_HOST_SNAPSHOT/\$repo/os/\$arch
EOF
    pacman_conf="$TOOLS_DIR/arch-host/etc/pacman.conf"
    sed -i \
        -e 's/^ParallelDownloads = .*/ParallelDownloads = 2/' \
        -e 's/^DownloadUser = .*/DownloadUser = root/' \
        "$pacman_conf"
    # These are [options] directives. Appending after the final repository section
    # leaves pacman's downloader sandbox enabled and prevents it from reading the
    # WSL-bound CA bundle under PRoot. Delete old misplaced lines before inserting.
    sed -i \
        -e '/^DisableSandbox$/d' \
        -e '/^DisableDownloadTimeout$/d' \
        -e '/^DownloadUser = /a DisableSandbox\
DisableDownloadTimeout' \
        "$pacman_conf"

    # GnuPG agent sockets cannot be created reliably from inside an unprivileged
    # host PRoot. Initialize the disposable host pacman keyring with WSL's GnuPG;
    # package verification inside Arch still uses SigLevel=Required.
    key_dir="$TOOLS_DIR/arch-host/etc/pacman.d/gnupg"
    if ! gpg --homedir "$key_dir" --batch --list-secret-keys >/dev/null 2>&1; then
        rm -rf "$key_dir"
        mkdir -m 700 -p "$key_dir"
        gpg --homedir "$key_dir" --batch --pinentry-mode loopback --passphrase '' \
            --quick-generate-key \
            'SpatialStudio Host Pacman Key <build@spatialstudio.invalid>' \
            rsa2048 sign 0 >/dev/null 2>&1
        gpg --homedir "$key_dir" --batch --import \
            "$TOOLS_DIR/arch-host/usr/share/pacman/keyrings/archlinux.gpg" \
            >/dev/null 2>&1
        while IFS=: read -r key_id _; do
            [[ -n "$key_id" && "${key_id:0:1}" != '#' ]] || continue
            gpg --homedir "$key_dir" --batch --yes --pinentry-mode loopback \
                --passphrase '' --quick-lsign-key "$key_id" >/dev/null 2>&1
        done < "$TOOLS_DIR/arch-host/usr/share/pacman/keyrings/archlinux-trusted"
        gpg --homedir "$key_dir" --batch --import-ownertrust \
            "$TOOLS_DIR/arch-host/usr/share/pacman/keyrings/archlinux-trusted" \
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
