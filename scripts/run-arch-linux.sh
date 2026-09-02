#!/usr/bin/env bash
# Runs an existing repository script inside the project-local Arch bootstrap.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

[[ $# -ge 1 ]] || die "usage: $0 <repo-relative-script> [args...]"
arch_script="$1"
shift
require_file "$REPO_ROOT/$arch_script"

proot_bin="$TOOLS_DIR/host-proot/usr/bin/proot"
arch_root="$TOOLS_DIR/arch-host"
[[ -x "$proot_bin" && -x "$arch_root/usr/bin/pacman" ]] || \
    die "Arch build domain missing; run scripts/bootstrap-ubuntu-linux.sh or scripts/bootstrap-arch-linux.sh"

env_args=(
    HOME=/root
    LANG=C.UTF-8
    PATH=/usr/local/sbin:/usr/local/bin:/usr/bin
    REPO_DIR=/work
)
for name in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY no_proxy NO_PROXY; do
    if [[ -n "${!name:-}" ]]; then
        env_args+=("$name=${!name}")
    fi
done

binds=(-b /proc -b /dev -b /sys -b "$REPO_ROOT:/work")
[[ -f /etc/resolv.conf ]] && binds+=(-b /etc/resolv.conf:/etc/resolv.conf)
[[ -d /etc/ssl/certs ]] && binds+=(-b /etc/ssl/certs:/etc/ssl/certs)

"$proot_bin" -0 -r "$arch_root" \
    "${binds[@]}" -w /work /usr/bin/env -i "${env_args[@]}" \
    /bin/bash "/work/$arch_script" "$@"
