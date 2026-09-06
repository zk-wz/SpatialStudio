#!/usr/bin/env bash
# One-time, explicit provisioning for the optional GUI applications used by
# SpatialStudio development tests. This is not part of the product rootfs.

set -Eeuo pipefail

readonly SCHEMA_VERSION=1
readonly PROVISION_VERSION=6
readonly MODE="${1:-}"
readonly REQUEST_ID="${2:-manual}"
readonly STATE_DIR=/var/lib/spatialstudio/test-apps
readonly WORK_DIR=/home/spatialdesktop/.spatialstudio-test-apps
readonly RESULT_FILE="$WORK_DIR/result-$REQUEST_ID.env"
readonly LOG_FILE="$WORK_DIR/provision-$REQUEST_ID.log"
readonly MARKER_FILE="$STATE_DIR/provision-v${PROVISION_VERSION}-${MODE}.marker"
readonly PACMAN_CONFIG=/run/spatialstudio/test-apps-pacman.conf
readonly MIRRORLIST=/etc/pacman.d/mirrorlist
readonly PACMAN_SYNC_DIR=/var/lib/pacman/sync
readonly GUI_COMPAT_BIN=/usr/local/lib/spatialstudio-gui-compat
readonly PACKAGES=(
    mpv
    imv
    chromium
    thunar
    mousepad
    gimp
    libreoffice-fresh
    libreoffice-fresh-zh-cn
    gtk3
    glycin
    ttf-carlito
    ttf-caladea
    ttf-liberation
)

case "$MODE" in
    local|device) ;;
    *)
        echo "用法：$0 local|device [request-id]" >&2
        exit 64
        ;;
esac
[[ "$REQUEST_ID" =~ ^[A-Za-z0-9._-]{1,80}$ ]] || {
    echo "错误：request-id 只允许 1～80 个字母、数字、点、下划线或连字符" >&2
    exit 64
}
[[ $(id -u) -eq 0 ]] || {
    echo "错误：测试软件部署器必须由 guest root 执行" >&2
    exit 77
}

mkdir -p "$WORK_DIR" "$STATE_DIR" /run/spatialstudio
touch "$LOG_FILE"
chmod 0644 "$LOG_FILE"
if [[ "$MODE" == local ]]; then
    exec > >(tee -a "$LOG_FILE") 2>&1
else
    exec >>"$LOG_FILE" 2>&1
fi

write_result() {
    local status=$1 exit_code=$2 detail=$3
    local tmp="$RESULT_FILE.tmp.$$"
    {
        printf 'schema=%s\n' "$SCHEMA_VERSION"
        printf 'request_id=%s\n' "$REQUEST_ID"
        printf 'mode=%s\n' "$MODE"
        printf 'status=%s\n' "$status"
        printf 'exit_code=%s\n' "$exit_code"
        printf 'detail=%s\n' "$detail"
        printf 'provision_version=%s\n' "$PROVISION_VERSION"
    } >"$tmp"
    chmod 0644 "$tmp"
    mv -f "$tmp" "$RESULT_FILE"
}

on_exit() {
    local exit_code=$?
    if ((exit_code != 0)); then
        write_result failed "$exit_code" "guest provisioning failed; inspect $LOG_FILE"
    fi
}
trap on_exit EXIT

write_pacman_config() {
    sed -E \
        -e '/^DisableSandbox$/d' \
        -e 's/^DownloadUser[[:space:]]*=.*/DownloadUser = root/' \
        -e '/^DownloadUser = root$/a DisableSandbox' \
        /etc/pacman.conf >"$PACMAN_CONFIG.tmp"
    grep -q '^DownloadUser = root$' "$PACMAN_CONFIG.tmp" || {
        echo "错误：/etc/pacman.conf 没有可适配的 DownloadUser 配置" >&2
        return 1
    }
    chmod 0644 "$PACMAN_CONFIG.tmp"
    mv -f "$PACMAN_CONFIG.tmp" "$PACMAN_CONFIG"
}

write_mirrorlist() {
    mkdir -p "$(dirname "$MIRRORLIST")"
    cat >"$MIRRORLIST.tmp" <<'EOF'
# SpatialDesktop-maintained Arch Linux ARM mirrors (device-validated, docs phase3 §14.6)
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/$repo
EOF
    chmod 0644 "$MIRRORLIST.tmp"
    mv -f "$MIRRORLIST.tmp" "$MIRRORLIST"
}

install_packages() {
    local attempt
    mkdir -p "$PACMAN_SYNC_DIR"
    for attempt in 1 2 3; do
        # A database downloaded during a mirror rollout can have a local mtime
        # newer than the mirror's Last-Modified value. Remove only sync DBs so
        # pacman cannot keep referencing packages already retired by mirrors.
        rm -f "$PACMAN_SYNC_DIR"/*.db "$PACMAN_SYNC_DIR"/*.db.sig \
            "$PACMAN_SYNC_DIR"/*.db.part "$PACMAN_SYNC_DIR"/*.db.sig.part
        echo "[test-apps] pacman 完整签名事务（第 $attempt/3 次）"
        if pacman --config "$PACMAN_CONFIG" -Syu --needed --noconfirm \
            --disable-download-timeout -- "${PACKAGES[@]}"; then
            return 0
        fi
        if ((attempt < 3)); then
            echo "[test-apps] 镜像滚动期事务失败；30 秒后删除同步数据库并完整重试"
            sleep 30
        fi
    done
    return 1
}

ensure_keyring() {
    if [[ -s /etc/pacman.d/gnupg/pubring.kbx || -s /etc/pacman.d/gnupg/pubring.gpg ]] &&
        [[ -s /etc/pacman.d/gnupg/trustdb.gpg ]]; then
        return
    fi
    echo "[test-apps] 初始化 Arch Linux ARM 公钥环"
    pacman-key --init
    pacman-key --populate archlinuxarm
}

install_gui_compatibility() {
    mkdir -p "$GUI_COMPAT_BIN" /usr/local/bin
    if ! grep -Eq '^[0-9a-f]{32}$' /etc/machine-id 2>/dev/null; then
        dbus-uuidgen > /etc/machine-id
    fi
    chmod 0444 /etc/machine-id

    cat >"$GUI_COMPAT_BIN/bwrap" <<'EOF'
#!/usr/bin/env bash
# SpatialStudio optional-app Glycin compatibility shim. Android/PRoot cannot
# create Glycin 2.1's nested namespace. Never execute an arbitrary command.
set -euo pipefail
while (($#)); do
    case "$1" in
        /usr/lib/glycin-loaders/*|/usr/bin/true)
            program=$1
            shift
            exec "$program" "$@"
            ;;
    esac
    shift
done
echo "SpatialStudio Glycin shim rejected bwrap argv" >&2
exit 126
EOF
    chmod 0755 "$GUI_COMPAT_BIN/bwrap"

    cat >/usr/local/bin/thunar <<'EOF'
#!/usr/bin/env bash
# Thunar needs a session bus for Xfconf. Keep it scoped to this optional app,
# and expose only the allowlisted Glycin loader shim through PATH.
set -euo pipefail
export PATH="/usr/local/lib/spatialstudio-gui-compat:${PATH:-/usr/local/bin:/usr/bin}"
export GDK_BACKEND="${GDK_BACKEND:-wayland}"
exec dbus-run-session -- /usr/bin/thunar "$@"
EOF
    chmod 0755 /usr/local/bin/thunar

    cat >/usr/local/bin/mousepad <<'EOF'
#!/usr/bin/env bash
# Mousepad persists settings through dconf and GTK loads icons through Glycin.
# Give it a scoped session bus and only the allowlisted loader shim in PATH.
set -euo pipefail
export PATH="/usr/local/lib/spatialstudio-gui-compat:${PATH:-/usr/local/bin:/usr/bin}"
export GDK_BACKEND="${GDK_BACKEND:-wayland}"
exec dbus-run-session -- /usr/bin/mousepad "$@"
EOF
    chmod 0755 /usr/local/bin/mousepad

    cat >/usr/local/bin/gimp <<'EOF'
#!/usr/bin/env bash
# GIMP 3 owns a D-Bus GUI name and GTK/MyPaint resources load through Glycin.
# Keep both compatibility requirements scoped to this optional application.
set -euo pipefail
export PATH="/usr/local/lib/spatialstudio-gui-compat:${PATH:-/usr/local/bin:/usr/bin}"
export GDK_BACKEND="${GDK_BACKEND:-wayland}"
exec dbus-run-session -- /usr/bin/gimp "$@"
EOF
    chmod 0755 /usr/local/bin/gimp

    cat >/usr/local/bin/libreoffice <<'EOF'
#!/usr/bin/env bash
# SpatialStudio test-only LibreOffice launcher. It bypasses oosplash because
# Android SELinux denies its /proc/version read, and retries soffice exit 81.
set -u
export PATH="/usr/local/lib/spatialstudio-gui-compat:${PATH:-/usr/local/bin:/usr/bin}"
export GDK_BACKEND="${GDK_BACKEND:-wayland}"
export SAL_USE_VCLPLUGIN="${SAL_USE_VCLPLUGIN:-gtk3}"
case "${0##*/}" in
    localc) set -- --calc "$@" ;;
    loimpress) set -- --impress "$@" ;;
    lowriter) set -- --writer "$@" ;;
esac
for attempt in 1 2; do
    /usr/lib/libreoffice/program/soffice.bin "$@"
    exit_code=$?
    [[ $exit_code -eq 81 ]] || exit "$exit_code"
done
exit 81
EOF
    chmod 0755 /usr/local/bin/libreoffice
    ln -sfn libreoffice /usr/local/bin/localc
    ln -sfn libreoffice /usr/local/bin/loimpress
    ln -sfn libreoffice /usr/local/bin/lowriter
}

install_runtime_configs() {
    mkdir -p /usr/local/bin /etc
    if [[ "$MODE" == local ]]; then
        cat >/usr/local/bin/mpv <<'EOF'
#!/bin/sh
# SpatialStudio-managed local emulator: functional software rendering only.
exec env LIBGL_ALWAYS_SOFTWARE=true GALLIUM_DRIVER=llvmpipe MESA_LOADER_DRIVER_OVERRIDE=swrast /usr/bin/mpv "$@"
EOF
        cat >/etc/chromium-flags.conf <<'EOF'
# SpatialStudio-managed local emulator flags: functional software rendering only.
--ozone-platform=wayland
--no-sandbox
--disable-gpu-sandbox
--disable-gpu
EOF
    else
        if [[ -f /usr/local/bin/mpv ]] &&
            head -n 3 /usr/local/bin/mpv | grep -q SpatialStudio-managed; then
            rm -f /usr/local/bin/mpv
        fi
        cat >/etc/chromium-flags.conf <<'EOF'
# SpatialStudio-managed Chromium flags.
# PRoot cannot host Chromium's setuid / user-namespace sandbox.
--ozone-platform=wayland
--no-sandbox
--disable-gpu-sandbox
--use-gl=angle
--use-angle=opengles
--disable-features=Vulkan
--ignore-gpu-blocklist
EOF
    fi
    if [[ -e /usr/local/bin/mpv ]]; then
        chmod 0755 /usr/local/bin/mpv
    fi
    chmod 0644 /etc/chromium-flags.conf
    cp /etc/chromium-flags.conf /etc/chrome-flags.conf
    chmod 0644 /etc/chrome-flags.conf
}

ready() {
    [[ -f "$MARKER_FILE" ]] || return 1
    pacman -Q "${PACKAGES[@]}" >/dev/null 2>&1 || return 1
    [[ -x /usr/bin/mpv ]] || return 1
    [[ -x /usr/bin/imv ]] || return 1
    [[ -x /usr/bin/chromium ]] || return 1
    [[ -x /usr/bin/thunar ]] || return 1
    [[ -x /usr/bin/mousepad ]] || return 1
    [[ -x /usr/bin/gimp ]] || return 1
    [[ -x /usr/lib/libreoffice/program/soffice.bin ]] || return 1
    if [[ "$MODE" == local ]]; then
        [[ -x /usr/local/bin/mpv ]] || return 1
    elif [[ -e /usr/local/bin/mpv ]]; then
        [[ -x /usr/local/bin/mpv ]] || return 1
        if head -n 3 /usr/local/bin/mpv | grep -q SpatialStudio-managed; then
            return 1
        fi
    fi
    [[ -x /usr/local/bin/thunar ]] || return 1
    [[ -x /usr/local/bin/mousepad ]] || return 1
    [[ -x /usr/local/bin/gimp ]] || return 1
    [[ -x /usr/local/bin/localc ]] || return 1
    [[ -x /usr/local/bin/loimpress ]] || return 1
    [[ -x /usr/local/bin/lowriter ]] || return 1
    [[ -x "$GUI_COMPAT_BIN/bwrap" ]] || return 1
    grep -Eq '^[0-9a-f]{32}$' /etc/machine-id || return 1
    return 0
}

exec 9>/run/spatialstudio/test-apps-provision.lock
flock -w 30 9 || {
    echo "错误：另一个测试软件安装事务仍在运行" >&2
    exit 75
}

echo "[test-apps] request=$REQUEST_ID mode=$MODE provision=v$PROVISION_VERSION"
if ready; then
    echo "[test-apps] 已安装且后置条件完整；跳过网络和 pacman 事务"
    write_result already-ready 0 "all packages, binaries, wrappers, and marker verified"
    trap - EXIT
    exit 0
fi

echo "[test-apps] 将执行完整签名 Syu，并安装：${PACKAGES[*]}"
echo "[test-apps] 首次事务会下载数百 MiB；rootfs 重置前无需重复安装"
ensure_keyring
write_pacman_config
write_mirrorlist
install_packages

if grep -q '^#zh_CN.UTF-8 UTF-8' /etc/locale.gen; then
    sed -i 's/^#zh_CN.UTF-8 UTF-8/zh_CN.UTF-8 UTF-8/' /etc/locale.gen
fi
locale-gen
install_gui_compatibility
install_runtime_configs

{
    printf 'schema=%s\n' "$SCHEMA_VERSION"
    printf 'provision_version=%s\n' "$PROVISION_VERSION"
    printf 'mode=%s\n' "$MODE"
    pacman -Q "${PACKAGES[@]}"
} >"$MARKER_FILE.tmp"
chmod 0644 "$MARKER_FILE.tmp"
mv -f "$MARKER_FILE.tmp" "$MARKER_FILE"

ready || {
    echo "错误：pacman 已返回成功，但至少一个安装后置条件未满足" >&2
    exit 70
}

echo "[test-apps] 安装与后置条件核验完成"
pacman -Q "${PACKAGES[@]}"
write_result ready 0 "packages and compatibility launchers installed and verified"
trap - EXIT
