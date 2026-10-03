#!/usr/bin/env bash
# 固定真机包基线：只下载完整升级/依赖集合，不在主机或设备安装应用。
set -euo pipefail
root=/work/tmp/appcenter-first/solve-root
cache=/work/downloads/appcenter/input
config=/work/tmp/appcenter-first/pacman.conf
[[ -f "$root/var/lib/pacman/local/ALPM_DB_VERSION" && -f "$config" ]]
mkdir -p "$cache"
pacman --config "$config" --root "$root" --dbpath "$root/var/lib/pacman" --cachedir "$cache" --noconfirm -Syyuw --needed mousepad vulkan-icd-loader vulkan-tools libdrm libglvnd libxml2 zstd systemd-libs
pacman --config "$config" --root "$root" --dbpath "$root/var/lib/pacman" --cachedir "$cache" -Sup --print-format '%r|%n|%v|%f' mousepad vulkan-icd-loader vulkan-tools libdrm libglvnd libxml2 zstd systemd-libs > /work/tmp/appcenter-first/solution.txt
