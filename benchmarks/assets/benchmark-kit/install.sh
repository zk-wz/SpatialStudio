#!/usr/bin/env bash
set -euo pipefail

KIT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
KIT_UID=$(stat -c %u "$KIT_DIR")
KIT_GID=$(stat -c %g "$KIT_DIR")
if [[ $KIT_DIR == /home/spatialdesktop/* ]] && id spatialdesktop >/dev/null 2>&1; then
    KIT_UID=$(id -u spatialdesktop)
    KIT_GID=$(id -g spatialdesktop)
fi
CACHE_DIR="$KIT_DIR/.cache"
SOURCE_DIR="$CACHE_DIR/sources"
BIN_DIR="$CACHE_DIR/bin"
BUNDLED_SOURCE_DIR="$KIT_DIR/vendor/sources"
ZSTD_URL=https://github.com/facebook/zstd/releases/download/v1.5.7/zstd-1.5.7.tar.gz
ZSTD_SHA256=eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3
STREAM_URL=https://raw.githubusercontent.com/jeffhammond/STREAM/6703f7504a38a8da96b353cadafa64d3c2d7a2d3/stream.c
STREAM_SHA256=c388924eb140fda95f534cdb808ae7f1f8ebb18da41d8aec1b512a3c8d303c9b

if [[ ${EUID:-$(id -u)} -ne 0 && ${BENCH_INSTALL_SKIP_PACKAGES:-0} != 1 ]]; then
    printf '%s\n' '需要 root 安装 Arch 软件包。SpatialDesktop 中请执行：'
    printf "  su -c 'cd %q && ./install.sh'\n" "$KIT_DIR"
    exit 2
fi

mkdir -p "$SOURCE_DIR" "$BIN_DIR" "$KIT_DIR/work" "$KIT_DIR/results"

if [[ ${BENCH_INSTALL_SKIP_PACKAGES:-0} != 1 ]]; then
    command -v pacman >/dev/null || { echo '只支持 pacman/Arch 系统。' >&2; exit 3; }
    if [[ ! -s /etc/pacman.d/gnupg/pubring.gpg && ! -s /etc/pacman.d/gnupg/pubring.kbx ]]; then
        command -v pacman-key >/dev/null || { echo '缺少 pacman-key，无法初始化签名钥匙圈。' >&2; exit 3; }
        echo '初始化 Arch Linux ARM pacman 签名钥匙圈…'
        pacman-key --init
        pacman-key --populate archlinuxarm
    fi
    PACMAN_CONFIG=/etc/pacman.conf
    if grep -qE '^DownloadUser[[:space:]]*=' /etc/pacman.conf; then
        PACMAN_CONFIG="$CACHE_DIR/pacman-proot.conf"
        sed -E 's/^DownloadUser[[:space:]]*=.*/DownloadUser = root/' /etc/pacman.conf > "$PACMAN_CONFIG"
        if ! grep -q '^DisableSandbox$' "$PACMAN_CONFIG"; then
            sed -i '/^DownloadUser = root$/a DisableSandbox' "$PACMAN_CONFIG"
        fi
        echo '检测到 pacman 下载沙箱配置：PRoot 安装使用 DownloadUser=root + DisableSandbox。'
    fi
    pacman --config "$PACMAN_CONFIG" -Syu --needed --noconfirm \
        base-devel curl fio glmark2 mesa-utils python stress-ng sysbench time \
        util-linux vkmark vulkan-tools wayland
else
    echo 'BENCH_INSTALL_SKIP_PACKAGES=1：仅验证安装器，不修改软件包。'
fi

fetch_checked() {
    local url=$1 expected=$2 output=$3
    if [[ -f $output ]] && printf '%s  %s\n' "$expected" "$output" | sha256sum -c - >/dev/null 2>&1; then
        return
    fi
    curl -fL --retry 3 --connect-timeout 20 -o "$output.part" "$url"
    printf '%s  %s\n' "$expected" "$output.part" | sha256sum -c -
    mv -f "$output.part" "$output"
}

seed_or_fetch_checked() {
    local bundled=$1 url=$2 expected=$3 output=$4
    if [[ -f $bundled ]] && printf '%s  %s\n' "$expected" "$bundled" | sha256sum -c - >/dev/null 2>&1; then
        cp -f "$bundled" "$output.part"
        printf '%s  %s\n' "$expected" "$output.part" | sha256sum -c -
        mv -f "$output.part" "$output"
        return
    fi
    fetch_checked "$url" "$expected" "$output"
}

seed_or_fetch_checked "$BUNDLED_SOURCE_DIR/zstd-1.5.7.tgz" \
    "$ZSTD_URL" "$ZSTD_SHA256" "$SOURCE_DIR/zstd-1.5.7.tar.gz"
seed_or_fetch_checked "$BUNDLED_SOURCE_DIR/stream.c" \
    "$STREAM_URL" "$STREAM_SHA256" "$SOURCE_DIR/stream.c"

if command -v cc >/dev/null; then
    cc -O3 -fopenmp -DSTREAM_ARRAY_SIZE=10000000 -DNTIMES=10 \
        "$SOURCE_DIR/stream.c" -o "$BIN_DIR/stream"
elif [[ ${BENCH_INSTALL_SKIP_PACKAGES:-0} != 1 ]]; then
    echo '未找到 C 编译器。' >&2
    exit 4
fi

find "$KIT_DIR" -name '*.sh' -type f -exec chmod 0755 {} +
if [[ ${EUID:-$(id -u)} -eq 0 ]]; then
    chown -R "$KIT_UID:$KIT_GID" "$CACHE_DIR" "$KIT_DIR/work" "$KIT_DIR/results"
fi
echo
echo '安装完成。返回普通用户后执行：'
printf '  cd %q\n' "$KIT_DIR"
echo '  ./run.sh list'
echo '  ./run.sh all'
