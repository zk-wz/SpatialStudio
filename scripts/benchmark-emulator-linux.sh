#!/usr/bin/env bash
# Builds and runs the portable benchmark suite in the exact Arch Linux ARM
# rootfs + guest-base assets packaged by the Android application.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

readonly EMULATOR_SCHEMA=2
readonly EMULATOR_DIR="$REPO_ROOT/tmp/benchmark-emulator"
readonly ROOTFS_DIR="$EMULATOR_DIR/rootfs"
readonly ROOTFS_STAGING="$EMULATOR_DIR/rootfs.staging"
readonly HOME_DIR="$EMULATOR_DIR/home"
readonly STATE_FILE="$EMULATOR_DIR/state.json"
readonly RUNTIME_LOCK_FILE="$EMULATOR_DIR/runtime.lock"
readonly KIT_SOURCE="$REPO_ROOT/benchmarks/assets/benchmark-kit"
readonly KIT_GUEST_DIR="$HOME_DIR/spatial-benchmarks"
readonly TEST_CASES_SOURCE="$HOME_DIR/SpatialStudioTestCases"
readonly TEST_CASES_GUEST_DIR="/home/spatialdesktop/SpatialStudioTestCases"
readonly GUI_RUNTIME_DIR="$EMULATOR_DIR/gui-runtime"
readonly GUI_LOG_FILE="$EMULATOR_DIR/weston.log"
readonly GUEST_TMP_DIR="$EMULATOR_DIR/guest-tmp"
readonly VERSION_MANIFEST="$REPO_ROOT/versions/manifest.json"

readonly QEMU_VERSION="10.2.1+ds-1ubuntu3.2"
readonly QEMU_DEB="qemu-user_10.2.1+ds-1ubuntu3.2_amd64.deb"
readonly QEMU_URL="https://archive.ubuntu.com/ubuntu/pool/universe/q/qemu/$QEMU_DEB"
readonly QEMU_SHA256="f0585a9676a039f46607f185b3657c1e78c1ba4187595724cc567fcc1ae0d1b9"
readonly QEMU_BINARY_SHA256="e1dc1eb07f2c205a22ac489240578d14d396d767a35bb3734a5ef12f1848ed20"
readonly QEMU_CACHE="$DOWNLOADS_DIR/tools/qemu-user/$QEMU_DEB"
readonly QEMU_DIR="$TOOLS_DIR/qemu-user-$QEMU_VERSION"
readonly QEMU_BIN="$QEMU_DIR/usr/bin/qemu-aarch64"

GUEST_BASE_ACTUAL_SHA=""
GUEST_BASE_EXPECTED_SHA=""
GUEST_BASE_MANIFEST_SHA=""
ROOTFS_ASSET=""
GUEST_BASE_ASSET=""
ASSET_SOURCE="manifest"
SOURCE_APK_SHA=""
SOURCE_APK_RELATIVE=""
GUEST_INIT_SOURCE=""
GUEST_INIT_SHA=""

usage() {
    cat <<'EOF'
用法：scripts/benchmark-emulator-linux.sh <命令> [参数]

命令：
  build                 构建/校验同 APK 镜像的 AArch64 用户态容器
  import-apk [APK]      从 APK 显式导入并替换 rootfs/home；不删除仓库 SpatialStudioTestCases/
  smoke                 在已有文件系统中运行脚本级 smoke（性能数字不可比较）
  run <suite args...>   以 uid 1000 运行基线，如 run target compute/cpu-prime-single
  install               在容器内完整 Syu 并安装基线依赖（慢，会修改临时容器）
  install-packages <package...>
                        完整 Syu 后安装指定 Arch 包并持久保存在当前 rootfs
  provision-test-apps   一次性安装 mpv、imv、LibreOffice、Chromium、Thunar、Mousepad、GIMP 及兼容包装器
  test-apps-smoke       headless Weston 下验证可选应用实际请求 xdg_toplevel
  gui                   自动选择 Wayland/X11，启动已有文件系统，不读取 APK
  gui-smoke             用 headless Weston 验证 GUI socket 和 guest foot，不打开窗口
  gui-wayland-smoke     在宿主 Wayland 中短时创建桌面并验证 guest foot
  gui-x11-smoke         在当前 DISPLAY 短时创建 X11 桌面并验证 guest foot
  gui-exec <command...> 从另一个 WSL 终端在已运行 GUI 会话中执行客体命令
  gui-shell             从另一个 WSL 终端进入已运行 GUI 会话的客体 shell
  exec <command...>     以 uid 1000 执行任意 AArch64 guest 命令
  root <command...>     以模拟 root 执行任意 AArch64 guest 命令
  shell                 进入 uid 1000 的交互 shell

环境变量：
  BENCH_PROFILE=smoke|quick|standard|soak（run 时默认 standard）
  BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE=1
                        允许使用当前签名仓库重建但与冻结 APK SHA 不同的 overlay；
                        state 会记录 guestBaseMatchesApk=false
  BENCH_EMULATOR_ASSET_MODE=manifest|apk
                        apk 模式逐字节使用 BENCH_EMULATOR_APK 中的 rootfs/guest-base
  BENCH_EMULATOR_APK=<repo 内 APK 路径>
容器、持久 home 与结果位于 tmp/benchmark-emulator/。测试集先用
push-test-case-linux.sh local all|diff 复制到持久 home。QEMU/PRoot 复现 AArch64 用户态，
但使用宿主 WSL 内核与存储；GPU、温度、PICO Surface 和性能分数必须在真机采集。
EOF
}

manifest_value() {
    local path=$1
    python3 - "$VERSION_MANIFEST" "$path" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as stream:
    value = json.load(stream)
for part in sys.argv[2].split("."):
    value = value[part]
print(value)
PY
}

ensure_qemu() {
    require_command curl
    require_command dpkg-deb
    download_file "$QEMU_URL" "$QEMU_CACHE" "$QEMU_SHA256"
    if [[ ! -x "$QEMU_BIN" ]]; then
        mkdir -p "$QEMU_DIR"
        dpkg-deb -x "$QEMU_CACHE" "$QEMU_DIR"
    fi
    require_file "$QEMU_BIN"
    sha256_check "$QEMU_BINARY_SHA256" "$QEMU_BIN" || die "QEMU binary SHA-256 mismatch: $QEMU_BIN"
    "$QEMU_BIN" --version | head -n 1
}

extract_apk_member() {
    local apk=$1 member=$2 output=$3 label=$4
    local staging="$output.staging"
    rm -f -- "$staging"
    if ! unzip -p "$apk" "$member" > "$staging"; then
        rm -f -- "$staging"
        die "APK is missing or cannot read $label ($member): $apk"
    fi
    if [[ ! -s "$staging" ]]; then
        rm -f -- "$staging"
        die "APK contains an empty $label ($member): $apk"
    fi
    mv "$staging" "$output"
}

ensure_assets() {
    local rootfs_name expected actual apk apk_cache apk_member embedded_guest_sha final_apk_sha manifest_cache
    rootfs_name=$(manifest_value upstream.rootfs.asset)
    GUEST_BASE_MANIFEST_SHA=$(manifest_value upstream.guestBase.artifactSha256)
    ASSET_SOURCE=${BENCH_EMULATOR_ASSET_MODE:-manifest}

    if [[ "$ASSET_SOURCE" == apk ]]; then
        require_command unzip
        apk=${BENCH_EMULATOR_APK:-$REPO_ROOT/SpatialStudio/app/build/outputs/apk/debug/app-debug.apk}
        [[ "$apk" == /* ]] || apk="$REPO_ROOT/$apk"
        case "$apk" in
            "$REPO_ROOT"/*) ;;
            *) die "BENCH_EMULATOR_APK must stay inside the project: $apk" ;;
        esac
        if [[ ! -f "$apk" ]]; then
            die "required APK is missing: $apk; build it with ./scripts/build-linux.sh --skip-bootstrap"
        fi
        if ! SOURCE_APK_SHA=$(sha256sum "$apk" | awk '{print $1}'); then
            die "cannot hash APK before extraction: $apk"
        fi
        SOURCE_APK_RELATIVE=${apk#"$REPO_ROOT/"}
        apk_cache="$EMULATOR_DIR/apk-assets/$SOURCE_APK_SHA"
        mkdir -p "$apk_cache"

        ROOTFS_ASSET="$apk_cache/$rootfs_name"
        GUEST_BASE_ASSET="$apk_cache/guest-base.tar.zst"
        GUEST_INIT_SOURCE="$apk_cache/libspatial_guestinit.so"
        for apk_member in "assets/rootfs/$rootfs_name" "assets/guest-base.tar.zst"; do
            local output="$ROOTFS_ASSET"
            [[ "$apk_member" != assets/guest-base.tar.zst ]] || output="$GUEST_BASE_ASSET"
            if [[ ! -f "$output" ]]; then
                extract_apk_member "$apk" "$apk_member" "$output" "required asset"
            fi
        done
        extract_apk_member "$apk" "lib/arm64-v8a/libspatial_guestinit.so" \
            "$GUEST_INIT_SOURCE" "arm64 guest-init"
        chmod 0755 "$GUEST_INIT_SOURCE"
        GUEST_INIT_SHA=$(sha256sum "$GUEST_INIT_SOURCE" | awk '{print $1}')

        expected=$(manifest_value upstream.rootfs.assetSha256)
        actual=$(sha256sum "$ROOTFS_ASSET" | awk '{print $1}')
        [[ "$actual" == "$expected" ]] || \
            die "APK rootfs asset SHA-256 mismatch: expected=$expected actual=$actual"
        GUEST_BASE_ACTUAL_SHA=$(sha256sum "$GUEST_BASE_ASSET" | awk '{print $1}')
        manifest_cache="$apk_cache/guest-base-manifest.json"
        extract_apk_member "$apk" assets/guest-base-manifest.json \
            "$manifest_cache" "guest-base manifest"
        if ! embedded_guest_sha=$(python3 - "$manifest_cache" <<'PY'
import json
import sys

try:
    with open(sys.argv[1], encoding="utf-8") as stream:
        value = json.load(stream)["assetSha256"]
except (OSError, KeyError, TypeError, ValueError, json.JSONDecodeError) as error:
    print(f"invalid guest-base manifest: {error}", file=sys.stderr)
    raise SystemExit(1)
if not isinstance(value, str) or len(value) != 64:
    print("invalid guest-base manifest: assetSha256 must be a 64-character string", file=sys.stderr)
    raise SystemExit(1)
print(value)
PY
        ); then
            die "APK guest-base manifest is not valid JSON: $manifest_cache"
        fi
        [[ "$GUEST_BASE_ACTUAL_SHA" == "$embedded_guest_sha" ]] || \
            die "APK guest-base manifest mismatch: expected=$embedded_guest_sha actual=$GUEST_BASE_ACTUAL_SHA"
        if ! final_apk_sha=$(sha256sum "$apk" | awk '{print $1}'); then
            die "APK disappeared during extraction: $apk"
        fi
        [[ "$final_apk_sha" == "$SOURCE_APK_SHA" ]] || \
            die "APK changed during extraction: before=$SOURCE_APK_SHA after=$final_apk_sha"
        GUEST_BASE_EXPECTED_SHA=$GUEST_BASE_ACTUAL_SHA
        return
    fi

    [[ "$ASSET_SOURCE" == manifest ]] || die "invalid BENCH_EMULATOR_ASSET_MODE: $ASSET_SOURCE"
    ROOTFS_ASSET="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/$rootfs_name"
    GUEST_BASE_ASSET="$REPO_ROOT/SpatialStudio/app/guest-base-asset/guest-base.tar.zst"

    expected=$(manifest_value upstream.rootfs.assetSha256)
    actual=""
    [[ ! -f "$ROOTFS_ASSET" ]] || actual=$(sha256sum "$ROOTFS_ASSET" | awk '{print $1}')
    if [[ "$actual" != "$expected" ]]; then
        bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
    fi

    expected=$(manifest_value upstream.guestBase.artifactSha256)
    actual=""
    [[ ! -f "$GUEST_BASE_ASSET" ]] || actual=$(sha256sum "$GUEST_BASE_ASSET" | awk '{print $1}')
    if [[ "$actual" != "$expected" && ${BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE:-0} != 1 ]]; then
        bash "$REPO_ROOT/scripts/fetch-guest-base-linux.sh"
    fi

    expected=$(manifest_value upstream.rootfs.assetSha256)
    actual=$(sha256sum "$ROOTFS_ASSET" | awk '{print $1}')
    [[ "$actual" == "$expected" ]] || die "rootfs asset SHA-256 mismatch: expected=$expected actual=$actual"

    expected=$(manifest_value upstream.guestBase.artifactSha256)
    actual=$(sha256sum "$GUEST_BASE_ASSET" | awk '{print $1}')
    GUEST_BASE_EXPECTED_SHA=$expected
    GUEST_BASE_ACTUAL_SHA=$actual
    if [[ "$actual" != "$expected" ]]; then
        [[ ${BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE:-0} == 1 ]] || \
            die "guest-base asset SHA-256 mismatch: expected=$expected actual=$actual; recover the frozen APK asset or explicitly set BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE=1"
        log "WARNING: rebuilt guest-base differs from frozen APK: expected=$expected actual=$actual"
    fi
}

expected_state() {
    printf '%s|%s|%s|%s|%s|%s|%s\n' \
        "$EMULATOR_SCHEMA" \
        "$ASSET_SOURCE" \
        "$SOURCE_APK_SHA" \
        "$(manifest_value upstream.rootfs.rootfsVersion)" \
        "$(manifest_value upstream.rootfs.assetSha256)" \
        "$GUEST_BASE_EXPECTED_SHA" \
        "$GUEST_BASE_ACTUAL_SHA"
}

current_state() {
    [[ -f "$STATE_FILE" ]] || return 1
    python3 - "$STATE_FILE" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as stream:
    state = json.load(stream)
print("{}|{}|{}|{}|{}|{}|{}".format(
    state["schemaVersion"], state["assetSource"], state.get("sourceApkSha256", ""),
    state["rootfsVersion"],
    state["rootfsAssetSha256"], state["guestBaseExpectedSha256"],
    state["guestBaseAssetSha256"],
))
PY
}

prune_superseded_local_db() {
    local marker="$ROOTFS_STAGING/usr/local/share/spatialdesktop/guest-base-superseded-local-db-v1"
    local local_db="$ROOTFS_STAGING/var/lib/pacman/local"
    local entry
    [[ -f "$marker" ]] || return 0
    while IFS= read -r entry; do
        [[ -n "$entry" ]] || continue
        [[ "$entry" =~ ^[A-Za-z0-9@._+:-]+$ && "$entry" != "." && "$entry" != ".." ]] || \
            die "unsafe superseded ALPM entry in guest-base: $entry"
        if [[ -d "$local_db/$entry" ]]; then
            rm -rf -- "$local_db/$entry"
        fi
    done < "$marker"
}

remove_emulator_tree() {
    local target=$1
    case "$target" in
        "$REPO_ROOT/tmp/benchmark-emulator/rootfs"|\
        "$REPO_ROOT/tmp/benchmark-emulator/rootfs.staging"|\
        "$REPO_ROOT/tmp/benchmark-emulator/home") ;;
        *) die "refusing unsafe emulator tree removal: $target" ;;
    esac
    [[ -e "$target" ]] || return 0
    if [[ "$target" == "$ROOTFS_DIR" ]]; then
        local attempt
        for attempt in $(seq 1 100); do
            if [[ ! -e "$target/run/spatialstudio-gui" && ! -e "$target/host-rootfs" ]]; then
                break
            fi
            sleep 0.05
        done
        [[ ! -e "$target/run/spatialstudio-gui" && ! -e "$target/host-rootfs" ]] || \
            die "local emulator still has active PRoot bind paths; close GUI/shell commands before import-apk"
    fi
    find -P "$target" -type d -exec chmod u+rwx {} +
    rm -rf -- "$target"
}

provision_emulator_identity() {
    mkdir -p "$ROOTFS_STAGING/home/spatialdesktop"
    if ! grep -q '^spatialdesktop:' "$ROOTFS_STAGING/etc/passwd"; then
        printf '%s\n' 'spatialdesktop:x:1000:1000:SpatialDesktop:/home/spatialdesktop:/bin/bash' \
            >> "$ROOTFS_STAGING/etc/passwd"
    fi
    if ! grep -q '^spatialdesktop:' "$ROOTFS_STAGING/etc/group"; then
        printf '%s\n' 'spatialdesktop:x:1000:' >> "$ROOTFS_STAGING/etc/group"
    fi
    mkdir -p "$ROOTFS_STAGING/etc/pacman.d"
    printf '%s\n' \
        '# SpatialDesktop-maintained Arch Linux ARM mirrors' \
        'Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/$repo' \
        'Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/$repo' \
        'Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/$repo' \
        'Server = http://tw.mirror.archlinuxarm.org/aarch64/$repo' \
        'Server = http://tw2.mirror.archlinuxarm.org/aarch64/$repo' \
        > "$ROOTFS_STAGING/etc/pacman.d/mirrorlist"
    printf '%s\n' 'LANG=C.UTF-8' > "$ROOTFS_STAGING/etc/locale.conf"
    printf '%s\n' '127.0.0.1 localhost' '::1 localhost' > "$ROOTFS_STAGING/etc/hosts"
    printf '%s\n' \
        "SPATIALDESKTOP_ROOTFS_VERSION=$(manifest_value upstream.rootfs.rootfsVersion)" \
        "SPATIALDESKTOP_ASSET_SHA256=$(manifest_value upstream.rootfs.assetSha256)" \
        "SPATIALDESKTOP_SOURCE_URL=$(manifest_value upstream.rootfs.url)" \
        > "$ROOTFS_STAGING/etc/spatialdesktop-release"
    write_proot_pacman_config "$ROOTFS_STAGING"
    python3 - "$ROOTFS_STAGING/etc/shadow" "$ROOTFS_STAGING/etc/pam.d/system-auth" "$ROOTFS_STAGING/etc/passwd" <<'PY'
import pathlib
import sys

# Match RootfsManager: upstream UID 1000 lookups may resolve to alarm.
passwd = pathlib.Path(sys.argv[3])
if passwd.is_symlink() or not passwd.is_file():
    raise RuntimeError("invalid passwd file")
original = passwd.read_text()
lines = original.split("\n")
for index, line in enumerate(lines):
    fields = line.split(":")
    if fields[0] in {"alarm", "spatialdesktop"}:
        if len(fields) != 7:
            raise RuntimeError("invalid persistent-home passwd entry")
        fields[5] = "/home/spatialdesktop"
        lines[index] = ":".join(fields)
updated = "\n".join(lines)
if updated != original:
    passwd.write_text(updated)

shadow = pathlib.Path(sys.argv[1])
default_hash = "$6$8EzC3MLlZB49TRza$qpobSIITPVQr4JhGVzNeRzi.OZVozlH/u/We3LnFLJ70cqrRWf80K86077hecDzfsSP.C3q4x3tyPPDx0kH1s1"
if shadow.is_file():
    lines = shadow.read_text().splitlines()
    for index, line in enumerate(lines):
        if not line.startswith("root:"):
            continue
        current = line.split(":", 2)[1]
        if "$y$" in current or current.startswith(("!", "*")):
            lines[index] = f"root:{default_hash}::0:99999:7:::"
        break
    else:
        lines.append(f"root:{default_hash}::0:99999:7:::")
    shadow.write_text("\n".join(lines) + "\n")

pam = pathlib.Path(sys.argv[2])
if pam.is_file():
    lines = pam.read_text().splitlines()
    for index, line in enumerate(lines):
        if line.lstrip().startswith("password") and "pam_unix.so" in line and "sha512" not in line:
            lines[index] = line + " sha512"
            break
    pam.write_text("\n".join(lines) + "\n")
PY
    mkdir -p "$ROOTFS_STAGING/etc/xdg/foot" "$ROOTFS_STAGING/etc"
    printf '%s\n' \
        '# SpatialStudio-managed' \
        '[main]' \
        'font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14' \
        'dpi-aware=no' \
        'pad=8x8' \
        '[scrollback]' \
        'lines=10000' \
        'multiplier=3.0' \
        '[mouse]' \
        'hide-when-typing=yes' \
        '[key-bindings]' \
        'clipboard-copy=Control+Shift+c XF86Copy' \
        'clipboard-paste=Control+v Control+Shift+v XF86Paste' \
        > "$ROOTFS_STAGING/etc/xdg/foot/foot.ini"
    printf '%s\n' \
        '# SpatialStudio-managed Chromium flags.' \
        '# PRoot cannot host Chromium setuid/user-namespace sandbox.' \
        '--ozone-platform=wayland' '--no-sandbox' '--disable-gpu-sandbox' \
        '--use-gl=angle' '--use-angle=opengles' '--disable-features=Vulkan' \
        '--ignore-gpu-blocklist' \
        > "$ROOTFS_STAGING/etc/chromium-flags.conf"
    cp "$ROOTFS_STAGING/etc/chromium-flags.conf" "$ROOTFS_STAGING/etc/chrome-flags.conf"
    write_local_mpv_wrapper "$ROOTFS_STAGING"
    if [[ -n "$GUEST_INIT_SOURCE" ]]; then
        install -Dm755 "$GUEST_INIT_SOURCE" "$ROOTFS_STAGING/sbin/guest-init"
        mkdir -p "$ROOTFS_STAGING/usr/local/bin"
        ln -sfn /sbin/guest-init "$ROOTFS_STAGING/usr/local/bin/su"
    fi
    python3 - "$ROOTFS_STAGING/etc/group" <<'PY'
import pathlib
import sys
p = pathlib.Path(sys.argv[1])
lines = p.read_text().splitlines()
groups = {"video", "render", "input", "audio"}
updated = []
for line in lines:
    parts = line.split(":")
    if len(parts) >= 3 and parts[0] in groups:
        members = [item for item in (parts[3].split(",") if len(parts) >= 4 else []) if item]
        if "spatialdesktop" not in members:
            members.append("spatialdesktop")
        line = ":".join(parts[:3]) + ":" + ",".join(members)
    updated.append(line)
p.write_text("\n".join(updated) + "\n")
PY
}

write_local_mpv_wrapper() {
    local root_dir=$1
    local wrapper="$root_dir/usr/local/bin/mpv"
    mkdir -p "$root_dir/usr/local/bin"
    if [[ ! -x "$root_dir/usr/bin/mpv" ]]; then
        if [[ -f "$wrapper" ]] && grep -q 'SpatialStudio-managed' "$wrapper"; then
            rm -f -- "$wrapper"
        fi
        return
    fi
    if [[ ! -e "$wrapper" ]] || grep -q 'SpatialStudio-managed' "$wrapper"; then
        printf '%s\n' \
            '#!/bin/sh' \
            '# SpatialStudio-managed local emulator: functional software rendering only.' \
            'exec env LIBGL_ALWAYS_SOFTWARE=true GALLIUM_DRIVER=llvmpipe MESA_LOADER_DRIVER_OVERRIDE=swrast /usr/bin/mpv "$@"' \
            > "$wrapper"
        chmod 0755 "$wrapper"
    fi
}

write_proot_pacman_config() {
    local root_dir=$1
    local source="$root_dir/etc/pacman.conf"
    local output="$root_dir/etc/pacman-local-emulator.conf"
    require_file "$source"
    sed -E \
        -e '/^DisableSandbox$/d' \
        -e 's/^DownloadUser[[:space:]]*=.*/DownloadUser = root/' \
        -e '/^DownloadUser = root$/a DisableSandbox' \
        "$source" > "$output.staging"
    if ! grep -q '^DownloadUser = root$' "$output.staging"; then
        rm -f -- "$output.staging"
        die "local emulator pacman.conf has no supported DownloadUser setting"
    fi
    chmod 0644 "$output.staging"
    mv "$output.staging" "$output"
}

provision_emulator_home() {
    mkdir -p "$HOME_DIR/.config/mpv"
    local mpv_conf="$HOME_DIR/.config/mpv/mpv.conf"
    if [[ ! -f "$mpv_conf" ]] || grep -q 'SpatialStudio-managed' "$mpv_conf"; then
        printf '%s\n' \
            '# SpatialStudio-managed' \
            '# Local QEMU/Weston uses llvmpipe; GPU and frame-rate results are not comparable.' \
            'vo=gpu-next' 'gpu-api=opengl' 'gpu-context=wayland' 'gpu-sw=yes' \
            'profile=fast' 'ao=null' 'hwdec=no' > "$mpv_conf"
    fi
}

require_test_cases() {
    [[ -d "$TEST_CASES_SOURCE" ]] || \
        die "测试用例目录不存在；请先运行 ./scripts/push-test-case-linux.sh local all 上传测试用例。"
}

validate_test_case_arguments() {
    local argument relative host_path
    for argument in "$@"; do
        if [[ "$argument" == "$TEST_CASES_GUEST_DIR" ]]; then
            continue
        fi
        if [[ "$argument" == "$TEST_CASES_GUEST_DIR"/* ]]; then
            relative=${argument#"$TEST_CASES_GUEST_DIR/"}
            host_path="$TEST_CASES_SOURCE/$relative"
            [[ -e "$host_path" ]] || \
                die "指定模拟器测试用例不存在：SpatialStudioTestCases/$relative"
        fi
    done
}

write_state() {
    local output=$1
    python3 - "$output" \
        "$EMULATOR_SCHEMA" \
        "$(manifest_value upstream.rootfs.rootfsVersion)" \
        "$(manifest_value upstream.rootfs.assetSha256)" \
        "$GUEST_BASE_EXPECTED_SHA" \
        "$GUEST_BASE_ACTUAL_SHA" \
        "$GUEST_BASE_MANIFEST_SHA" \
        "$ASSET_SOURCE" \
        "$SOURCE_APK_SHA" \
        "$SOURCE_APK_RELATIVE" \
        "$GUEST_INIT_SHA" \
        "$QEMU_VERSION" <<'PY'
import json
import sys

output, schema, rootfs_version, rootfs_sha, guest_base_expected, guest_base_sha, guest_base_manifest, asset_source, source_apk_sha, source_apk_relative, guest_init_sha, qemu_version = sys.argv[1:]
with open(output, "w", encoding="utf-8") as stream:
    json.dump({
        "schemaVersion": int(schema),
        "validationLevel": "V1",
        "assetSource": asset_source,
        "sourceApk": source_apk_relative,
        "sourceApkSha256": source_apk_sha,
        "guestInitSha256": guest_init_sha,
        "rootfsVersion": rootfs_version,
        "rootfsAssetSha256": rootfs_sha,
        "guestBaseExpectedSha256": guest_base_expected,
        "guestBaseAssetSha256": guest_base_sha,
        "guestBaseManifestSha256": guest_base_manifest,
        "guestBaseMatchesRequestedSource": guest_base_sha == guest_base_expected,
        "guestBaseMatchesApk": asset_source == "apk" and guest_base_sha == guest_base_expected,
        "guestBaseMatchesManifest": guest_base_sha == guest_base_manifest,
        "qemuVersion": qemu_version,
        "persistentHome": "/home/spatialdesktop",
        "testCasesGuestPath": "/home/spatialdesktop/SpatialStudioTestCases",
        "performanceComparable": False,
    }, stream, ensure_ascii=False, indent=2)
    stream.write("\n")
PY
}

sync_benchmark_kit() {
    mkdir -p "$KIT_GUEST_DIR"
    tar -C "$KIT_SOURCE" \
        --exclude='./.cache' --exclude='./results' --exclude='./work' \
        -cf - . | tar -C "$KIT_GUEST_DIR" -xf -
    find "$KIT_GUEST_DIR" -name '*.sh' -type f -exec chmod 0755 {} +
}

build_emulator() {
    mkdir -p "$EMULATOR_DIR"
    require_command flock
    local import_lock_fd
    exec {import_lock_fd}> "$RUNTIME_LOCK_FILE"
    flock -n "$import_lock_fd" || \
        die "local emulator has a running guest command; close GUI/shell/exec commands before import-apk"
    ensure_qemu
    ensure_assets

    if [[ ${BENCH_EMULATOR_FORCE_IMPORT:-0} != 1 ]] && \
        [[ -d "$ROOTFS_DIR" ]] && \
        [[ "$(current_state 2>/dev/null || true)" == "$(expected_state)" ]]; then
        log "benchmark emulator image already matches the requested asset set"
        write_state "$ROOTFS_DIR/etc/spatialstudio-benchmark-emulator.json"
        write_state "$STATE_FILE"
        provision_emulator_home
        sync_benchmark_kit
        flock -u "$import_lock_fd"
        exec {import_lock_fd}>&-
        return
    fi

    [[ "$ROOTFS_STAGING" == "$REPO_ROOT/tmp/benchmark-emulator/rootfs.staging" ]] || \
        die "refusing unsafe emulator staging path: $ROOTFS_STAGING"
    [[ "$ROOTFS_DIR" == "$REPO_ROOT/tmp/benchmark-emulator/rootfs" ]] || \
        die "refusing unsafe emulator rootfs path: $ROOTFS_DIR"
    remove_emulator_tree "$ROOTFS_STAGING"
    mkdir -p "$ROOTFS_STAGING"

    log "extracting rootfs $(basename "$ROOTFS_ASSET")"
    tar --zstd --delay-directory-restore --warning=no-unknown-keyword \
        -xf "$ROOTFS_ASSET" -C "$ROOTFS_STAGING"
    log "applying guest-base overlay"
    tar --zstd --delay-directory-restore --warning=no-unknown-keyword \
        -xf "$GUEST_BASE_ASSET" -C "$ROOTFS_STAGING"
    prune_superseded_local_db
    provision_emulator_identity
    write_state "$ROOTFS_STAGING/etc/spatialstudio-benchmark-emulator.json"

    remove_emulator_tree "$ROOTFS_DIR"
    mv "$ROOTFS_STAGING" "$ROOTFS_DIR"
    if [[ ${BENCH_EMULATOR_RESET_HOME:-0} == 1 ]]; then
        remove_emulator_tree "$HOME_DIR"
    fi
    write_state "$STATE_FILE"
    provision_emulator_home
    sync_benchmark_kit
    flock -u "$import_lock_fd"
    exec {import_lock_fd}>&-
    log "benchmark emulator built: $EMULATOR_DIR"
}

require_existing_emulator() {
    require_test_cases
    require_file "$STATE_FILE"
    require_file "$QEMU_BIN"
    require_file "$TOOLS_DIR/host-proot/usr/bin/proot"
    [[ -d "$ROOTFS_DIR" && -d "$HOME_DIR" ]] || \
        die "local emulator filesystem is not imported; run ./scripts/local-emulator-linux.sh import-apk"
    if ! python3 - "$STATE_FILE" "$EMULATOR_SCHEMA" \
        "${BENCH_EMULATOR_REQUIRE_APK_STATE:-0}" <<'PY'
import json
import sys

try:
    with open(sys.argv[1], encoding="utf-8") as stream:
        state = json.load(stream)
    asset_source = state["assetSource"]
    valid = (
        state["schemaVersion"] == int(sys.argv[2])
        and asset_source in {"manifest", "apk"}
        and (sys.argv[3] != "1" or asset_source == "apk")
    )
except (OSError, KeyError, TypeError, ValueError, json.JSONDecodeError):
    valid = False
if not valid:
    raise SystemExit(1)
PY
    then
        die "local emulator state is invalid; re-import it with ./scripts/local-emulator-linux.sh import-apk"
    fi
}

require_running_gui() {
    require_existing_emulator
    [[ -S "$GUI_RUNTIME_DIR/spatialstudio-0" ]] || \
        die "local emulator GUI is not running; keep ./scripts/local-emulator-linux.sh gui open in another WSL terminal"
}

install_guest_packages() {
    [[ $# -ge 1 ]] || { usage >&2; exit 64; }
    local package
    for package in "$@"; do
        [[ "$package" =~ ^[a-z0-9@._+:-]+$ ]] || \
            die "invalid Arch package name: $package"
    done
    require_existing_emulator
    write_proot_pacman_config "$ROOTFS_DIR"
    ensure_guest_pacman_keyring
    log "installing persistent local-emulator packages with full signed Syu: $*"
    run_guest root /root /usr/bin/pacman \
        --config /etc/pacman-local-emulator.conf \
        -Syu --needed --noconfirm -- "$@"
    write_local_mpv_wrapper "$ROOTFS_DIR"
    provision_emulator_home
}

provision_test_apps() {
    require_existing_emulator
    ensure_guest_pacman_keyring
    local provision_dir="$HOME_DIR/.spatialstudio-test-apps"
    local installer="$REPO_ROOT/scripts/assets/provision-test-apps-guest.sh"
    require_file "$installer"
    mkdir -p "$provision_dir"
    install -m 0755 "$installer" "$provision_dir/provision.sh"
    local request_id="local-$(date -u +%Y%m%dT%H%M%SZ)-$$"
    log "provisioning persistent local-emulator test applications; first run may take a long time under QEMU"
    run_guest root /root /usr/bin/bash \
        /home/spatialdesktop/.spatialstudio-test-apps/provision.sh local "$request_id"
    write_local_mpv_wrapper "$ROOTFS_DIR"
    provision_emulator_home
    require_file "$provision_dir/result-$request_id.env"
    grep -Eq '^status=(ready|already-ready)$' "$provision_dir/result-$request_id.env" || \
        die "local test-application provisioning did not report ready: $provision_dir/result-$request_id.env"
    log "local test applications are ready: $provision_dir/result-$request_id.env"
}

test_apps_smoke() {
    require_existing_emulator
    local marker="$ROOTFS_DIR/var/lib/spatialstudio/test-apps/provision-v5-local.marker"
    require_file "$marker"
    start_weston headless
    trap stop_weston EXIT INT TERM
    local smoke_dir="$HOME_DIR/.spatialstudio-test-apps/gui-smoke-$(date -u +%Y%m%dT%H%M%SZ)"
    mkdir -p "$smoke_dir"
    BENCH_EMULATOR_GUI_RUNTIME="$GUI_RUNTIME_DIR" \
        run_guest user /home/spatialdesktop /usr/bin/bash -s -- "$smoke_dir" <<'EOF'
set -euo pipefail
host_smoke_dir=$1
guest_smoke_dir="/home/spatialdesktop/.spatialstudio-test-apps/${host_smoke_dir##*/}"
mkdir -p "$guest_smoke_dir"

smoke_toplevel() {
    local name=$1 timeout_seconds=$2
    shift 2
    local log="$guest_smoke_dir/$name.log"
    local runtime_dir="/tmp/spatial-test-$name-$$"
    mkdir -p "$runtime_dir"
    setsid env WAYLAND_DEBUG=1 XDG_CACHE_HOME="$runtime_dir/cache" \
        XDG_CONFIG_HOME="$runtime_dir/config" "$@" >"$log" 2>&1 &
    local app_pid=$!
    local deadline=$((SECONDS + timeout_seconds))
    local passed=0
    while ((SECONDS < deadline)); do
        if grep -q 'get_toplevel' "$log"; then
            passed=1
            break
        fi
        if ! kill -0 "$app_pid" 2>/dev/null; then
            break
        fi
        sleep 1
    done
    kill -TERM -- "-$app_pid" 2>/dev/null || true
    sleep 1
    kill -KILL -- "-$app_pid" 2>/dev/null || true
    wait "$app_pid" 2>/dev/null || true
    rm -rf -- "$runtime_dir"
    if ((passed != 1)); then
        echo "FAILED $name: no xdg_toplevel within ${timeout_seconds}s" >&2
        tail -n 80 "$log" >&2 || true
        return 1
    fi
    echo "PASS $name: requested xdg_toplevel"
}

smoke_toplevel mpv 45 /usr/local/bin/mpv --no-config \
    --vo=gpu-next --gpu-api=opengl --gpu-context=wayland --gpu-sw=yes \
    --ao=null --hwdec=no --force-window=yes --idle=yes
smoke_toplevel imv 45 /usr/bin/imv \
    /home/spatialdesktop/SpatialStudioTestCases/images/checker-gradient.png
smoke_toplevel thunar 45 /usr/local/bin/thunar \
    /home/spatialdesktop/SpatialStudioTestCases
smoke_toplevel mousepad 45 /usr/local/bin/mousepad \
    /home/spatialdesktop/SpatialStudioTestCases/text/utf8-sample.txt
smoke_toplevel gimp 180 /usr/local/bin/gimp --no-splash \
    /home/spatialdesktop/SpatialStudioTestCases/images/checker-gradient.png
smoke_toplevel libreoffice-calc 90 /usr/local/bin/localc \
    -env:UserInstallation="file://$guest_smoke_dir/libreoffice-profile" \
    --norestore --nofirststartwizard
smoke_toplevel chromium 120 /usr/bin/chromium \
    --user-data-dir="$guest_smoke_dir/chromium-profile" \
    --no-first-run --disable-background-networking about:blank
EOF
    stop_weston
    trap - EXIT INT TERM
    log "local test-application GUI smoke passed: $smoke_dir"
}

ensure_guest_pacman_keyring() {
    local guest_keyring="$ROOTFS_DIR/etc/pacman.d/gnupg"
    if [[ -s "$guest_keyring/pubring.kbx" && -s "$guest_keyring/trustdb.gpg" ]]; then
        return
    fi

    local host_keyring="$TOOLS_DIR/arch-host/etc/pacman.d/gnupg"
    local trusted_file="$ROOTFS_DIR/usr/share/pacman/keyrings/archlinuxarm-trusted"
    require_command gpg
    require_file "$host_keyring/pubring.kbx"
    require_file "$host_keyring/trustdb.gpg"
    require_file "$trusted_file"

    local fingerprint trust remainder
    while IFS=: read -r fingerprint trust remainder; do
        [[ -n "$fingerprint" ]] || continue
        [[ "$fingerprint" =~ ^[A-F0-9]{40}$ && "$trust" == 4 ]] || \
            die "invalid Arch Linux ARM trusted-key record: $fingerprint:$trust"
        if ! gpg --batch --no-autostart --homedir "$host_keyring" \
            --with-colons --list-keys "$fingerprint" 2>/dev/null | \
            awk -F: '$1 == "pub" && ($2 == "f" || $2 == "u") { found=1 } END { exit !found }'; then
            die "project host keyring does not fully trust Arch Linux ARM key: $fingerprint"
        fi
    done < "$trusted_file"

    mkdir -p "$guest_keyring"
    install -m 0644 "$host_keyring/pubring.kbx" "$guest_keyring/pubring.kbx.staging"
    install -m 0644 "$host_keyring/trustdb.gpg" "$guest_keyring/trustdb.gpg.staging"
    mv "$guest_keyring/pubring.kbx.staging" "$guest_keyring/pubring.kbx"
    mv "$guest_keyring/trustdb.gpg.staging" "$guest_keyring/trustdb.gpg"
    chmod 0700 "$guest_keyring"
    log "seeded guest public keyring after verifying Arch Linux ARM trusted fingerprints"
}

run_guest() {
    local identity=$1 workdir=$2
    shift 2
    require_test_cases
    validate_test_case_arguments "$@"
    local proot_bin="$TOOLS_DIR/host-proot/usr/bin/proot"
    require_file "$proot_bin"
    require_command flock
    mkdir -p "$EMULATOR_DIR"
    local identity_args=(-i 1000:1000)
    local guest_home=/home/spatialdesktop guest_user=spatialdesktop
    if [[ "$identity" == root ]]; then
        identity_args=(-0)
        guest_home=/root
        guest_user=root
    fi
    # PRoot cannot translate bind(2) for a socket created in an unbound rootfs
    # directory. Chromium uses /tmp for its ProcessSingleton socket, so expose
    # a real host directory there just like the explicit Wayland socket bind.
    mkdir -p "$GUEST_TMP_DIR"
    chmod 1777 "$GUEST_TMP_DIR"
    local binds=(
        -b /proc
        -b /dev
        -b /sys
        -b "$GUEST_TMP_DIR:/tmp"
        -b "$HOME_DIR:/home/spatialdesktop"
    )
    local env_args=(
        "HOME=$guest_home"
        "USER=$guest_user"
        "LOGNAME=$guest_user"
        LANG=C.UTF-8
        PATH=/usr/local/sbin:/usr/local/bin:/usr/bin
        # /dev is a real host bind. PRoot-created pathname sockets in a
        # virtual /tmp cannot be stat'ed back reliably; Chromium's
        # ProcessSingleton therefore uses /dev/shm in the local emulator.
        TMPDIR=/dev/shm
        BENCH_EMULATED=1
        BENCH_PERFORMANCE_COMPARABLE=0
    )
    if [[ -n "${BENCH_EMULATOR_GUI_RUNTIME:-}" ]]; then
        binds+=(-b "$BENCH_EMULATOR_GUI_RUNTIME:/run/spatialstudio-gui")
        env_args+=(XDG_RUNTIME_DIR=/run/spatialstudio-gui WAYLAND_DISPLAY=spatialstudio-0)
    fi
    local name
    for name in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY no_proxy NO_PROXY; do
        if [[ -n "${!name:-}" ]]; then
            env_args+=("$name=${!name}")
        fi
    done
    [[ -f /etc/resolv.conf ]] && binds+=(-b /etc/resolv.conf:/etc/resolv.conf)

    flock --shared "$RUNTIME_LOCK_FILE" \
        "$proot_bin" -r "$ROOTFS_DIR" -q "$QEMU_BIN" "${identity_args[@]}" \
            "${binds[@]}" -w "$workdir" /usr/bin/env -i \
            "${env_args[@]}" "$@"
}

emulator_doctor() {
    run_guest user /home/spatialdesktop /bin/bash -lc \
        'set -e; test "$(uname -m)" = aarch64; test -x /usr/bin/foot; test -x /usr/bin/cc; test -d "$HOME/SpatialStudioTestCases"; test -d "$HOME/spatial-benchmarks"; printf "guest_arch=%s\n" "$(uname -m)"; printf "test_cases=%s\n" "$HOME/SpatialStudioTestCases"; sed -n "1,3p" /etc/os-release; cat /etc/spatialstudio-benchmark-emulator.json'
}

ensure_gui_host() {
    local weston="$TOOLS_DIR/arch-host/usr/bin/weston"
    [[ -x "$weston" ]] || \
        die "local GUI host is missing; run scripts/bootstrap-local-emulator-gui-linux.sh"
}

start_weston() {
    local backend=$1
    local display=${DISPLAY:-}
    local parent_socket=""
    local arch_root="$TOOLS_DIR/arch-host"
    local socket="$GUI_RUNTIME_DIR/spatialstudio-0"
    local socket_lock="$socket.lock"
    require_command bwrap
    ensure_gui_host
    if [[ "$backend" == wayland ]]; then
        parent_socket="$(python3 "$REPO_ROOT/scripts/lib/emulator_gui.py" socket)" || \
            die "Wayland backend requires a reachable host WAYLAND_DISPLAY socket"
    fi
    if [[ "$backend" == x11 && -z "$display" ]]; then
        die "DISPLAY is empty; configure XLaunch in this WSL shell and verify it with xclock"
    fi
    mkdir -p "$GUI_RUNTIME_DIR"
    chmod 0700 "$GUI_RUNTIME_DIR"
    rm -f -- "$socket" "$socket_lock" "$GUI_LOG_FILE"

    local bwrap_args=(
        --die-with-parent
        --unshare-user
        --uid 0
        --gid 0
        --ro-bind "$arch_root" /
        --proc /proc
        --dev /dev
        --ro-bind /sys /sys
        --bind "$REPO_ROOT" /work
        --bind "$GUI_RUNTIME_DIR" /run/spatialstudio-gui
        --tmpfs /tmp
    )
    if [[ "$backend" == wayland ]]; then
        bwrap_args+=(--ro-bind "$(dirname "$parent_socket")" /tmp/host-wayland)
    elif [[ "$backend" == x11 && -e /tmp/.X11-unix ]]; then
        bwrap_args+=(--ro-bind /tmp/.X11-unix /tmp/.X11-unix)
    fi
    if [[ "$backend" == x11 && -n "${XAUTHORITY:-}" && -f "$XAUTHORITY" ]]; then
        bwrap_args+=(
            --ro-bind "$XAUTHORITY" /run/host.Xauthority
            --setenv XAUTHORITY /run/host.Xauthority
        )
    fi
    local weston_args=(
        -B "$backend"
        --renderer=pixman
        --shell=desktop
        --socket=spatialstudio-0
        --idle-time=0
        --width=1920
        --height=1080
        --log=/work/tmp/benchmark-emulator/weston.log
    )
    [[ "$backend" != wayland ]] || \
        weston_args+=(--display="/tmp/host-wayland/$(basename "$parent_socket")")
    [[ "$backend" != headless ]] || weston_args+=(--fake-seat)
    "$(command -v bwrap)" "${bwrap_args[@]}" \
        --chdir /work \
        --setenv HOME /root \
        --setenv USER root \
        --setenv LANG C.UTF-8 \
        --setenv PATH /usr/local/sbin:/usr/local/bin:/usr/bin \
        --setenv XDG_RUNTIME_DIR /run/spatialstudio-gui \
        --setenv DISPLAY "$display" \
        --setenv LIBGL_ALWAYS_SOFTWARE 1 \
        /usr/bin/weston "${weston_args[@]}" &
    WESTON_PID=$!

    local attempt
    for attempt in $(seq 1 100); do
        [[ -S "$socket" ]] && return 0
        if ! kill -0 "$WESTON_PID" 2>/dev/null; then
            wait "$WESTON_PID" || true
            tail -n 80 "$GUI_LOG_FILE" >&2 || true
            die "Weston failed before creating the Wayland socket"
        fi
        sleep 0.1
    done
    tail -n 80 "$GUI_LOG_FILE" >&2 || true
    die "Weston did not create $socket within 10 seconds"
}

stop_weston() {
    if [[ -n "${WESTON_PID:-}" ]] && kill -0 "$WESTON_PID" 2>/dev/null; then
        kill "$WESTON_PID" 2>/dev/null || true
        wait "$WESTON_PID" 2>/dev/null || true
    fi
    WESTON_PID=""
    rm -f -- "$GUI_RUNTIME_DIR/spatialstudio-0" "$GUI_RUNTIME_DIR/spatialstudio-0.lock"
}

run_gui() {
    local backend=$1
    local mode=${2:-interactive}
    require_existing_emulator
    if [[ "$mode" == smoke ]]; then
        emulator_doctor
    fi
    start_weston "$backend"
    trap stop_weston EXIT INT TERM
    if [[ "$mode" == smoke ]]; then
        BENCH_EMULATOR_GUI_RUNTIME="$GUI_RUNTIME_DIR" run_guest user /home/spatialdesktop \
            /usr/bin/foot --log-level=info --title=SpatialStudio-local-emulator \
            /bin/bash -lc 'test -d "$HOME/SpatialStudioTestCases"; printf "local GUI smoke passed\n"; sleep 1'
        log "local emulator GUI smoke passed ($backend Weston + AArch64 foot)"
    else
        log "local emulator GUI ready (backend=$backend)"
        log "test cases are available inside the terminal at $TEST_CASES_GUEST_DIR"
        BENCH_EMULATOR_GUI_RUNTIME="$GUI_RUNTIME_DIR" run_guest user /home/spatialdesktop \
            /usr/bin/foot --title=SpatialStudio-local-emulator /bin/bash -l
    fi
    stop_weston
    trap - EXIT INT TERM
}

command=${1:-smoke}
shift || true
case "$command" in
    build)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        require_test_cases
        build_emulator
        emulator_doctor
        ;;
    import-apk)
        [[ $# -le 1 ]] || { usage >&2; exit 64; }
        require_test_cases
        [[ ! -S "$GUI_RUNTIME_DIR/spatialstudio-0" ]] || \
            die "local emulator GUI is running; close it before import-apk replaces rootfs/home"
        export BENCH_EMULATOR_ASSET_MODE=apk
        if [[ $# -eq 1 ]]; then
            export BENCH_EMULATOR_APK=$1
        fi
        export BENCH_EMULATOR_FORCE_IMPORT=1
        export BENCH_EMULATOR_RESET_HOME=1
        build_emulator
        emulator_doctor
        ;;
    smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        require_existing_emulator
        emulator_doctor
        run_guest root /home/spatialdesktop/spatial-benchmarks \
            /usr/bin/env BENCH_INSTALL_SKIP_PACKAGES=1 ./install.sh
        smoke_id="emulator-smoke-$(date -u +%Y%m%dT%H%M%SZ)"
        smoke_guest_dir="/home/spatialdesktop/spatial-benchmarks/results/$smoke_id"
        smoke_host_dir="$KIT_GUEST_DIR/results/$smoke_id"
        run_guest user /home/spatialdesktop/spatial-benchmarks \
            /usr/bin/env BENCH_PROFILE=smoke BENCH_EMULATOR_ROUTING_ONLY=1 \
            BENCH_RESULT_DIR="$smoke_guest_dir" ./run.sh all
        require_file "$smoke_host_dir/metrics.tsv"
        require_file "$smoke_host_dir/summary.csv"
        if awk -F '\t' 'NR > 1 && $8 == "FAILED" { found=1 } END { exit !found }' \
            "$smoke_host_dir/metrics.tsv"; then
            die "benchmark emulator smoke contains FAILED metrics: $smoke_host_dir/metrics.tsv"
        fi
        log "benchmark emulator smoke passed: $smoke_host_dir"
        ;;
    run)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        require_existing_emulator
        run_guest user /home/spatialdesktop/spatial-benchmarks \
            /usr/bin/env "BENCH_PROFILE=${BENCH_PROFILE:-standard}" ./run.sh "$@"
        ;;
    install)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        require_existing_emulator
        log "installing packages inside the persistent emulator filesystem; this may take a long time under QEMU"
        run_guest root /home/spatialdesktop/spatial-benchmarks ./install.sh
        ;;
    install-packages)
        install_guest_packages "$@"
        ;;
    provision-test-apps)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        provision_test_apps
        ;;
    test-apps-smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        test_apps_smoke
        ;;
    gui)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        backend="$(python3 "$REPO_ROOT/scripts/lib/emulator_gui.py" backend)"
        if [[ "$backend" == x11 ]]; then
            export DISPLAY="$("$REPO_ROOT/scripts/xserver-linux.sh" ensure)"
        fi
        run_gui "$backend"
        ;;
    gui-smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        run_gui headless smoke
        ;;
    gui-x11-smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        export DISPLAY="$("$REPO_ROOT/scripts/xserver-linux.sh" ensure)"
        run_gui x11 smoke
        ;;
    gui-wayland-smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        run_gui wayland smoke
        ;;
    gui-exec)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        require_test_cases
        validate_test_case_arguments "$@"
        require_running_gui
        BENCH_EMULATOR_GUI_RUNTIME="$GUI_RUNTIME_DIR" \
            run_guest user /home/spatialdesktop "$@"
        ;;
    gui-shell)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        require_running_gui
        BENCH_EMULATOR_GUI_RUNTIME="$GUI_RUNTIME_DIR" \
            run_guest user /home/spatialdesktop /bin/bash -l
        ;;
    exec)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        require_test_cases
        validate_test_case_arguments "$@"
        require_existing_emulator
        run_guest user /home/spatialdesktop "$@"
        ;;
    root)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        require_test_cases
        validate_test_case_arguments "$@"
        require_existing_emulator
        run_guest root /root "$@"
        ;;
    shell)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        require_existing_emulator
        run_guest user /home/spatialdesktop /bin/bash -l
        ;;
    -h|--help|help)
        usage
        ;;
    *)
        usage >&2
        exit 64
        ;;
esac
