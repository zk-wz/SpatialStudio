#!/usr/bin/env bash
# Ubuntu WSL/Linux host bootstrap. Nested Arch build domain still lives in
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
python3 -c 'import ensurepip, venv' >/dev/null 2>&1 || \
    die "Python venv support missing (install the distro python3-venv package)"
configure_java_proxy

mkdir -p "$TOOLS_DIR" "$DOWNLOADS_DIR"

bootstrap_prepare_android_sdk
bootstrap_prepare_rust
bootstrap_prepare_zig_and_meson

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

bootstrap_prepare_arch_build_domain

log "bootstrap complete"
log "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
log "ANDROID_NDK_HOME=$ANDROID_NDK_HOME"
