#!/usr/bin/env bash
# Use available cross tools for APK targets. Only package production needs pacman.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

[[ $# -ge 1 ]] || die "usage: $0 <repo-relative-script> [args...]"
arch_script="$1"
shift
require_file "$REPO_ROOT/$arch_script"

apk_cross_tools() {
    command -v aarch64-linux-gnu-gcc >/dev/null || return 1
    case "$arch_script" in
        scripts/guest-base/build-package-service-in-wsl.sh) return 0 ;;
        scripts/mesa/build-gpuclients-in-wsl.sh)
            command -v wayland-scanner >/dev/null &&
                [[ -f /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml ]] ;;
        *) return 1 ;;
    esac
}
if apk_cross_tools || command -v pacman >/dev/null 2>&1; then
    log "using host tools: $arch_script"
    export SPATIAL_BUILD_DOMAIN=host REPO_DIR="$REPO_ROOT"
    exec bash "$REPO_ROOT/$arch_script" "$@"
fi

proot_bin="$TOOLS_DIR/host-proot/usr/bin/proot"
arch_root="$TOOLS_DIR/arch-host"
[[ -x "$proot_bin" && -x "$arch_root/usr/bin/pacman" ]] || \
    die "Arch build domain missing; run scripts/bootstrap-linux.sh"

env_args=(
    HOME=/root
    LANG=C.UTF-8
    PATH=/usr/local/sbin:/usr/local/bin:/usr/bin
    REPO_DIR=/work
    SPATIAL_BUILD_DOMAIN=arch
    ANDROID_SDK_ROOT=/opt/android-sdk
    ANDROID_HOME=/opt/android-sdk
    ANDROID_NDK_HOME=/opt/android-ndk
)
for name in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY no_proxy NO_PROXY; do
    if [[ -n "${!name:-}" ]]; then
        env_args+=("$name=${!name}")
    fi
done

binds=(-b /proc -b /dev -b /sys -b "$REPO_ROOT:/work")
require_file "$ANDROID_SDK_ROOT/platforms/android-36/android.jar"
require_file "$ANDROID_NDK_HOME/source.properties"
binds+=(-b "$ANDROID_SDK_ROOT:/opt/android-sdk" -b "$ANDROID_NDK_HOME:/opt/android-ndk")
if [[ -d "$CARGO_HOME" ]]; then
    binds+=(-b "$CARGO_HOME:/opt/host-cargo")
    env_args+=(CARGO_HOME=/opt/host-cargo PATH=/opt/host-cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/bin)
fi
if [[ -d "$RUSTUP_HOME" ]]; then
    binds+=(-b "$RUSTUP_HOME:/opt/host-rustup")
    env_args+=(RUSTUP_HOME=/opt/host-rustup)
fi
[[ -f /etc/resolv.conf ]] && binds+=(-b /etc/resolv.conf:/etc/resolv.conf)
[[ -d /etc/ssl/certs ]] && binds+=(-b /etc/ssl/certs:/etc/ssl/certs)

"$proot_bin" -0 -r "$arch_root" \
    "${binds[@]}" -w /work /usr/bin/env -i "${env_args[@]}" \
    /bin/bash "/work/$arch_script" "$@"
