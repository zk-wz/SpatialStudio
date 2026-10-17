#!/usr/bin/env bash
# 项目内 ARM 目标依赖与构建目录；全局宿主工具不进入隔离 Arch 更新流程。
: "${REPO:?Set REPO before sourcing arch-build-common.sh}"
BUILD_ROOT="$REPO/upstream/build/arch"
SYSROOT="$REPO/tools/arch-arm-sysroot"
ARM_DB="$REPO/tools/arch-arm-db"
ARM_CONF="$REPO/tmp/archarm-pacman.conf"
ARM_CACHE="$REPO/downloads/arch-arm-packages"
ARM_GPGDIR="$REPO/tools/arch-host/etc/pacman.d/gnupg"

arch_pacman() {
  local arg target_root="" root_pending=0 has_cache=0
  for arg in "$@"; do
    if [[ $root_pending == 1 ]]; then
      target_root="$arg"
      root_pending=0
      continue
    fi
    case "$arg" in
      --root|-r) root_pending=1 ;;
      --root=*) target_root="${arg#--root=}" ;;
      -r?*) target_root="${arg#-r}" ;;
      --cachedir|--cachedir=*) has_cache=1 ;;
    esac
  done
  local -a options=(--gpgdir "$ARM_GPGDIR" --logfile "$REPO/tmp/arch-arm-pacman.log")
  if [[ $has_cache == 0 ]]; then
    options+=(--cachedir "$ARM_CACHE")
  fi
  mkdir -p "$REPO/tmp" "$ARM_CACHE"
  if [[ ${SPATIAL_BUILD_DOMAIN:-arch} == host ]]; then
    # PRoot only supplies ownership emulation for target extraction. It uses
    # the real host pacman, never a second host toolchain or global keyring.
    case "$target_root" in
      "$REPO"/*) ;;
      *)
        echo "FATAL: host arch_pacman requires an explicit project target --root/-r" >&2
        return 2
        ;;
    esac
    local proot="$REPO/tools/host-proot/usr/bin/proot"
    [[ -x "$proot" ]] || { echo "FATAL: project PRoot missing: $proot" >&2; return 2; }
    "$proot" -0 "$(command -v pacman)" "${options[@]}" "$@"
  else
    pacman "${options[@]}" "$@"
  fi
}
