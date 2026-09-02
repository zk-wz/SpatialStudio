#!/usr/bin/env bash
# Arch WSL host bootstrap. Nested Arch build domain still lives in
# tools/arch-host and is launched by scripts/run-arch-linux.sh.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$(cd "$(dirname "$0")" && pwd)/lib/bootstrap-linux-common.sh"
if [[ -f "$TOOLS_DIR/activate-host.sh" ]]; then
    # shellcheck disable=SC1091
    source "$TOOLS_DIR/activate-host.sh"
fi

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
require_command pkg-config
python3 -c 'import ensurepip, venv' >/dev/null 2>&1 || \
    die "Python venv support missing (Arch: python)"
configure_java_proxy

mkdir -p "$TOOLS_DIR" "$DOWNLOADS_DIR"

bootstrap_prepare_android_sdk
bootstrap_prepare_rust
bootstrap_prepare_zig_and_meson

# Host PRoot for Arch WSL. Build both PRoot and its talloc runtime from locked
# sources into tools/host-proot/ so this path does not run host apt or pacman.
host_proot="$TOOLS_DIR/host-proot/usr/bin/proot"
host_proot_stamp="$TOOLS_DIR/host-proot/.spatial-source-commit"
git -C "$REPO_ROOT" submodule update --init --checkout -- upstream/proot
proot_commit="$(git -C "$REPO_ROOT/upstream/proot" rev-parse HEAD)"
host_proot_build_id="$proot_commit:4:talloc-2.4.3"
if [[ ! -f "$host_proot_stamp" || "$(<"$host_proot_stamp")" != "$host_proot_build_id" ]]; then
    rm -rf "$TOOLS_DIR/host-proot"
    mkdir -p "$TOOLS_DIR/host-proot"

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

    host_talloc_build="$DOWNLOADS_DIR/tools/host-talloc-build"
    rm -rf "$host_talloc_build"
    (
        cd "$talloc_include"
        CC=gcc PYTHONHASHSEED=1 python3 buildtools/bin/waf configure \
            --out="$host_talloc_build" \
            --disable-rpath --disable-python --disable-symbol-versions
        CC=gcc PYTHONHASHSEED=1 python3 buildtools/bin/waf build
    )
    host_talloc="$host_talloc_build/default/libtalloc.so.2"
    [[ -f "$host_talloc" ]] || die "host talloc build missing: $host_talloc"

    host_lib="$TOOLS_DIR/host-proot/usr/lib/spatialdesktop"
    mkdir -p "$(dirname "$host_proot")" "$host_lib"
    cp -L "$host_talloc" "$host_lib/libtalloc.so.2"
    rpath_flag='-Wl,-rpath,\$$ORIGIN/../lib/spatialdesktop'
    # Binutils 2.47 may leave the orphan .rodata section near its default
    # 0x400000 image base even when -Ttext moves PRoot's freestanding x86_64
    # loader to 0x600000000000. Give both sections explicit nearby addresses;
    # older Ubuntu linkers accept the same stable layout.
    host_loader_ldflags='-static -nostdlib -Wl,--build-id=none,--section-start=.text=0x600000000000,--section-start=.rodata=0x600000001000,--rosegment,-z,noexecstack'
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
            "LOADER_LDFLAGS=$host_loader_ldflags" \
            proot
        install -m 0755 proot "$host_proot"
    )
    "$host_proot" --version >/dev/null
    printf '%s\n' "$host_proot_build_id" > "$host_proot_stamp"
fi

bootstrap_prepare_arch_build_domain

log "bootstrap complete"
log "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
log "ANDROID_NDK_HOME=$ANDROID_NDK_HOME"
