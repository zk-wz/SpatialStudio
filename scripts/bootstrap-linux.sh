#!/usr/bin/env bash
# Project-local WSL/Linux host bootstrap. All downloaded/generated files stay
# under downloads/ or tools/; the only project-root machine file is the
# gitignored SpatialStudio/local.properties.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
if [[ -f "$TOOLS_DIR/activate-host.sh" ]]; then
    # shellcheck disable=SC1091
    source "$TOOLS_DIR/activate-host.sh"
fi

ANDROID_CLI_REV="16111833"
ANDROID_CLI_SHA256="0877a1d048fe4a24efe2eff536ca4223f7adeb58648bb81909d33c446918cfa8"
ZIG_VERSION="0.16.0"
ZIG_SHA256="70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00"
ARCH_BOOTSTRAP_SHA256="9600cef264af08899eff8f8b9bb2dd141c748a0038b651256d335e489a8dd2f6"
ARCH_HOST_SNAPSHOT="2026/08/20"
ARCH_ARM_KEY_SHA256="6ce771e853f04a38a5b533cb33e61f877b9b06b58b6db051eb8a15d737a2332f"

require_command curl
require_command unzip
require_command rustup
require_command tar
require_command zstd
require_command sha256sum
require_command md5sum
require_command gcc
require_command make
require_command gpg
require_command git
require_command java
require_command python3
require_command bison
require_command m4
python3 -c 'import ensurepip, venv' >/dev/null 2>&1 || \
    die "Python venv support missing (install the distro python3-venv package)"
configure_java_proxy

mkdir -p "$TOOLS_DIR" "$DOWNLOADS_DIR"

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

sdkmanager="$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
"$sdkmanager" --sdk_root="$ANDROID_SDK_ROOT" \
    "platform-tools" \
    "platforms;android-36" \
    "build-tools;35.0.0" \
    "build-tools;36.0.0" \
    "ndk;29.0.13599879"
write_local_properties

mkdir -p "$CARGO_HOME" "$RUSTUP_HOME"
mkdir -p "$CARGO_HOME/bin"
if [[ ! -x "$CARGO_HOME/bin/rustup" ]]; then
    rustup_source="$(command -v rustup)"
    cp "$rustup_source" "$CARGO_HOME/bin/rustup"
fi
for proxy in cargo rustc rustdoc rustfmt cargo-fmt clippy-driver cargo-clippy; do
    ln -sfn rustup "$CARGO_HOME/bin/$proxy"
done
rustup toolchain install 1.88.0 --profile minimal --target aarch64-linux-android
rustup target add --toolchain 1.88.0 aarch64-unknown-linux-musl
rustup component add --toolchain 1.88.0 rustfmt

if ! cargo +1.88.0 ndk --version 2>/dev/null | grep -q '^cargo-ndk 4\.1\.2$'; then
    cargo +1.88.0 install cargo-ndk --version 4.1.2 --locked --force
fi
if ! "$CARGO_HOME/bin/cargo-zigbuild" --version 2>/dev/null | grep -q 'cargo-zigbuild 0.23.0'; then
    cargo +1.88.0 install cargo-zigbuild --version 0.23.0 --locked --force
fi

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

# Host PRoot lets this Ubuntu WSL run a project-local Arch bootstrap without
# sudo, another registered distro, or Docker Desktop integration. Ubuntu
# 20.04's packaged PRoot predates statx translation, so only reuse its talloc
# runtime and build the host binary from the repository's locked PRoot commit.
host_proot="$TOOLS_DIR/host-proot/usr/bin/proot"
host_proot_stamp="$TOOLS_DIR/host-proot/.spatial-source-commit"
git -C "$REPO_ROOT" submodule update --init --checkout -- upstream/proot
proot_commit="$(git -C "$REPO_ROOT/upstream/proot" rev-parse HEAD)"
host_proot_build_id="$proot_commit:2"
if [[ ! -f "$host_proot_stamp" || "$(<"$host_proot_stamp")" != "$host_proot_build_id" ]]; then
    require_command apt-get
    require_command dpkg-deb
    deb_dir="$DOWNLOADS_DIR/tools/host-proot"
    rm -rf "$TOOLS_DIR/host-proot"
    mkdir -p "$deb_dir" "$TOOLS_DIR/host-proot"
    (
        cd "$deb_dir"
        apt-get download libtalloc2
        for deb in ./*libtalloc2*.deb; do
            dpkg-deb -x "$deb" "$TOOLS_DIR/host-proot"
        done
    )

    host_src="$DOWNLOADS_DIR/tools/host-proot-src"
    rm -rf "$host_src"
    mkdir -p "$host_src"
    git -C "$REPO_ROOT/upstream/proot" archive HEAD | tar -x -C "$host_src"
    talloc_include="$REPO_ROOT/upstream/talloc-2.4.3"
    if [[ ! -f "$talloc_include/talloc.h" ]]; then
        talloc_tgz="$DOWNLOADS_DIR/talloc/talloc-2.4.3.tar.gz"
        download_file "https://www.samba.org/ftp/talloc/talloc-2.4.3.tar.gz" \
            "$talloc_tgz" \
            "dc46c40b9f46bb34dd97fe41f548b0e8b247b77a918576733c528e83abd854dd"
        tar -xzf "$talloc_tgz" -C "$REPO_ROOT/upstream"
    fi
    host_lib="$TOOLS_DIR/host-proot/usr/lib/x86_64-linux-gnu"
    mkdir -p "$(dirname "$host_proot")" "$host_lib"
    rpath_flag='-Wl,-rpath,\$$ORIGIN/../lib/x86_64-linux-gnu'
    (
        cd "$host_src/src"
        # glibc 2.43 exposes SYS_SECCOMP as an enum before defining its
        # self-referential feature macro. PRoot's fallback define can be seen
        # first on Ubuntu 26.04, so predeclare the same harmless macro.
        # compare_paths2 has a defensive empty-path return after its debug
        # assertions. Release the host helper with assertions disabled so an
        # Arch package symlink cannot abort the entire asset build.
        make -B -j"$(nproc)" \
            CC=gcc LD=gcc GIT=true \
            CPPFLAGS="-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE -DSYS_SECCOMP=SYS_SECCOMP -I. -I$host_src/src -I$talloc_include" \
            CFLAGS="-O2 -DNDEBUG -Wall -Wextra" \
            "LDFLAGS=-L$host_lib $rpath_flag -Wl,--no-as-needed -l:libtalloc.so.2" \
            proot
        install -m 0755 proot "$host_proot"
    )
    printf '%s\n' "$host_proot_build_id" > "$host_proot_stamp"
fi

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

log "bootstrap complete"
log "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
log "ANDROID_NDK_HOME=$ANDROID_NDK_HOME"
