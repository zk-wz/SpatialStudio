#!/usr/bin/env bash
# Builds and runs the portable benchmark suite in the exact Arch Linux ARM
# rootfs + guest-base assets packaged by the Android application.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

readonly EMULATOR_SCHEMA=1
readonly EMULATOR_DIR="$REPO_ROOT/tmp/benchmark-emulator"
readonly ROOTFS_DIR="$EMULATOR_DIR/rootfs"
readonly ROOTFS_STAGING="$EMULATOR_DIR/rootfs.staging"
readonly STATE_FILE="$EMULATOR_DIR/state.json"
readonly KIT_SOURCE="$REPO_ROOT/benchmarks/assets/benchmark-kit"
readonly KIT_GUEST_DIR="$ROOTFS_DIR/home/spatialdesktop/spatial-benchmarks"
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

usage() {
    cat <<'EOF'
用法：scripts/benchmark-emulator-linux.sh <命令> [参数]

命令：
  build                 构建/校验同 APK 镜像的 AArch64 用户态容器
  smoke                 构建后运行脚本级 smoke（默认；性能数字不可比较）
  run <suite args...>   以 uid 1000 运行基线，如 run target compute/cpu-prime-single
  install               在容器内完整 Syu 并安装基线依赖（慢，会修改临时容器）
  exec <command...>     以 uid 1000 执行任意 AArch64 guest 命令
  root <command...>     以模拟 root 执行任意 AArch64 guest 命令
  shell                 进入 uid 1000 的交互 shell

环境变量：
  BENCH_PROFILE=smoke|quick|standard|soak（run 时默认 standard）
  BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE=1
                        允许使用当前签名仓库重建但与冻结 APK SHA 不同的 overlay；
                        state 会记录 guestBaseMatchesApk=false

容器与结果位于 tmp/benchmark-emulator/。QEMU/PRoot 复现 AArch64 用户态，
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

ensure_assets() {
    local rootfs_name rootfs_asset guest_base_asset expected actual
    rootfs_name=$(manifest_value upstream.rootfs.asset)
    rootfs_asset="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/$rootfs_name"
    guest_base_asset="$REPO_ROOT/SpatialStudio/app/guest-base-asset/guest-base.tar.zst"

    expected=$(manifest_value upstream.rootfs.assetSha256)
    actual=""
    [[ ! -f "$rootfs_asset" ]] || actual=$(sha256sum "$rootfs_asset" | awk '{print $1}')
    if [[ "$actual" != "$expected" ]]; then
        bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
    fi

    expected=$(manifest_value upstream.guestBase.artifactSha256)
    actual=""
    [[ ! -f "$guest_base_asset" ]] || actual=$(sha256sum "$guest_base_asset" | awk '{print $1}')
    if [[ "$actual" != "$expected" && ${BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE:-0} != 1 ]]; then
        bash "$REPO_ROOT/scripts/fetch-guest-base-linux.sh"
    fi

    expected=$(manifest_value upstream.rootfs.assetSha256)
    actual=$(sha256sum "$rootfs_asset" | awk '{print $1}')
    [[ "$actual" == "$expected" ]] || die "rootfs asset SHA-256 mismatch: expected=$expected actual=$actual"

    expected=$(manifest_value upstream.guestBase.artifactSha256)
    actual=$(sha256sum "$guest_base_asset" | awk '{print $1}')
    GUEST_BASE_EXPECTED_SHA=$expected
    GUEST_BASE_ACTUAL_SHA=$actual
    if [[ "$actual" != "$expected" ]]; then
        [[ ${BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE:-0} == 1 ]] || \
            die "guest-base asset SHA-256 mismatch: expected=$expected actual=$actual; recover the frozen APK asset or explicitly set BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE=1"
        log "WARNING: rebuilt guest-base differs from frozen APK: expected=$expected actual=$actual"
    fi
}

expected_state() {
    printf '%s|%s|%s|%s|%s\n' \
        "$EMULATOR_SCHEMA" \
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
print("{}|{}|{}|{}|{}".format(
    state["schemaVersion"], state["rootfsVersion"],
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
}

write_state() {
    local output=$1
    python3 - "$output" \
        "$EMULATOR_SCHEMA" \
        "$(manifest_value upstream.rootfs.rootfsVersion)" \
        "$(manifest_value upstream.rootfs.assetSha256)" \
        "$GUEST_BASE_EXPECTED_SHA" \
        "$GUEST_BASE_ACTUAL_SHA" \
        "$QEMU_VERSION" <<'PY'
import json
import sys

output, schema, rootfs_version, rootfs_sha, guest_base_expected, guest_base_sha, qemu_version = sys.argv[1:]
with open(output, "w", encoding="utf-8") as stream:
    json.dump({
        "schemaVersion": int(schema),
        "rootfsVersion": rootfs_version,
        "rootfsAssetSha256": rootfs_sha,
        "guestBaseExpectedSha256": guest_base_expected,
        "guestBaseAssetSha256": guest_base_sha,
        "guestBaseMatchesApk": guest_base_sha == guest_base_expected,
        "qemuVersion": qemu_version,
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
    ensure_qemu
    ensure_assets
    mkdir -p "$EMULATOR_DIR"

    if [[ -d "$ROOTFS_DIR" ]] && [[ "$(current_state 2>/dev/null || true)" == "$(expected_state)" ]]; then
        log "benchmark emulator image already matches the requested asset set"
        sync_benchmark_kit
        return
    fi

    [[ "$ROOTFS_STAGING" == "$REPO_ROOT/tmp/benchmark-emulator/rootfs.staging" ]] || \
        die "refusing unsafe emulator staging path: $ROOTFS_STAGING"
    [[ "$ROOTFS_DIR" == "$REPO_ROOT/tmp/benchmark-emulator/rootfs" ]] || \
        die "refusing unsafe emulator rootfs path: $ROOTFS_DIR"
    rm -rf -- "$ROOTFS_STAGING"
    mkdir -p "$ROOTFS_STAGING"

    local rootfs_asset guest_base_asset
    rootfs_asset="$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/$(manifest_value upstream.rootfs.asset)"
    guest_base_asset="$REPO_ROOT/SpatialStudio/app/guest-base-asset/guest-base.tar.zst"
    log "extracting rootfs $(basename "$rootfs_asset")"
    tar --zstd --delay-directory-restore --warning=no-unknown-keyword \
        -xf "$rootfs_asset" -C "$ROOTFS_STAGING"
    log "applying guest-base overlay"
    tar --zstd --delay-directory-restore --warning=no-unknown-keyword \
        -xf "$guest_base_asset" -C "$ROOTFS_STAGING"
    prune_superseded_local_db
    provision_emulator_identity
    write_state "$ROOTFS_STAGING/etc/spatialstudio-benchmark-emulator.json"

    rm -rf -- "$ROOTFS_DIR"
    mv "$ROOTFS_STAGING" "$ROOTFS_DIR"
    write_state "$STATE_FILE"
    sync_benchmark_kit
    log "benchmark emulator built: $EMULATOR_DIR"
}

run_guest() {
    local identity=$1 workdir=$2
    shift 2
    local proot_bin="$TOOLS_DIR/host-proot/usr/bin/proot"
    require_file "$proot_bin"
    local identity_args=(-i 1000:1000)
    local guest_home=/home/spatialdesktop guest_user=spatialdesktop
    if [[ "$identity" == root ]]; then
        identity_args=(-0)
        guest_home=/root
        guest_user=root
    fi
    local binds=(-b /proc -b /dev -b /sys)
    local env_args=(
        "HOME=$guest_home"
        "USER=$guest_user"
        "LOGNAME=$guest_user"
        LANG=C.UTF-8
        PATH=/usr/local/sbin:/usr/local/bin:/usr/bin
        BENCH_EMULATED=1
        BENCH_PERFORMANCE_COMPARABLE=0
    )
    local name
    for name in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY no_proxy NO_PROXY; do
        if [[ -n "${!name:-}" ]]; then
            env_args+=("$name=${!name}")
        fi
    done
    [[ -f /etc/resolv.conf ]] && binds+=(-b /etc/resolv.conf:/etc/resolv.conf)

    "$proot_bin" -r "$ROOTFS_DIR" -q "$QEMU_BIN" "${identity_args[@]}" \
        "${binds[@]}" -w "$workdir" /usr/bin/env -i \
        "${env_args[@]}" "$@"
}

emulator_doctor() {
    run_guest user /home/spatialdesktop /bin/bash -lc \
        'set -e; test "$(uname -m)" = aarch64; test -x /usr/bin/foot; test -x /usr/bin/cc; printf "guest_arch=%s\n" "$(uname -m)"; sed -n "1,3p" /etc/os-release; cat /etc/spatialstudio-benchmark-emulator.json'
}

command=${1:-smoke}
shift || true
case "$command" in
    build)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        build_emulator
        emulator_doctor
        ;;
    smoke)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        build_emulator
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
        build_emulator
        run_guest user /home/spatialdesktop/spatial-benchmarks \
            /usr/bin/env "BENCH_PROFILE=${BENCH_PROFILE:-standard}" ./run.sh "$@"
        ;;
    install)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        build_emulator
        log "installing packages inside the disposable emulator; this may take a long time under QEMU"
        run_guest root /home/spatialdesktop/spatial-benchmarks ./install.sh
        ;;
    exec)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        build_emulator
        run_guest user /home/spatialdesktop "$@"
        ;;
    root)
        [[ $# -ge 1 ]] || { usage >&2; exit 64; }
        build_emulator
        run_guest root /root "$@"
        ;;
    shell)
        [[ $# -eq 0 ]] || { usage >&2; exit 64; }
        build_emulator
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
