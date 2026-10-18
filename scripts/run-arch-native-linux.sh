#!/usr/bin/env bash
# Run the project Arch toolchain in an ephemeral native user/mount namespace.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

if [[ "${1:-}" != "--inside-namespace" ]]; then
    [[ $# -ge 1 ]] || die "usage: $0 <repo-relative-script> [args...]"
    exec unshare --user --map-current-user --mount --keep-caps --propagation private -- "$REPO_ROOT/scripts/run-arch-native-linux.sh" --inside-namespace "$@"
fi
shift
[[ $# -ge 1 ]] || die "missing Arch build script"
arch_script="$1"
shift
case "$arch_script" in
    /*|../*|*/../*|*/..) die "Arch build script must stay inside the repository" ;;
esac
require_file "$REPO_ROOT/$arch_script"
arch_root="$TOOLS_DIR/arch-host"
[[ -x "$arch_root/usr/bin/setpriv" && -x "$arch_root/usr/bin/pacman" ]] || die "project Arch toolchain is missing"

# All mounts are private to this process tree; no mountpoint is created outside the project.
mount --bind "$REPO_ROOT" "$arch_root/work"
mount --rbind /proc "$arch_root/proc"
mount --rbind /dev "$arch_root/dev"
mount --rbind /sys "$arch_root/sys"
if [[ -f /etc/resolv.conf && -f "$arch_root/etc/resolv.conf" && ! -L "$arch_root/etc/resolv.conf" ]]; then
    mount --bind /etc/resolv.conf "$arch_root/etc/resolv.conf"
fi
if [[ -d /etc/ssl/certs && -d "$arch_root/etc/ssl/certs" && ! -L "$arch_root/etc/ssl/certs" ]]; then
    mount --bind /etc/ssl/certs "$arch_root/etc/ssl/certs"
fi
env_args=(HOME=/root LANG=C.UTF-8 PATH=/usr/local/sbin:/usr/local/bin:/usr/bin REPO_DIR=/work)
for name in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY no_proxy NO_PROXY; do
    if [[ -n "${!name:-}" ]]; then
        env_args+=("$name=${!name}")
    fi
done
# Drop namespace capabilities before executing any build code, while retaining the real UID.
cd "$REPO_ROOT"
exec chroot "$arch_root" /usr/bin/setpriv --bounding-set=-all --inh-caps=-all --ambient-caps=-all /usr/bin/env -i "${env_args[@]}" /bin/bash -c 'cd /work && exec /bin/bash "$@"' arch-native "/work/$arch_script" "$@"
