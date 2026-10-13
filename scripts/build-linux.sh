#!/usr/bin/env bash
# WSL/Linux Debug build gate and default full Debug-build entry.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
if [[ -f "$TOOLS_DIR/activate-host.sh" ]]; then
    # shellcheck disable=SC1091
    source "$TOOLS_DIR/activate-host.sh"
fi

skip_bootstrap=0
if [[ "${1:-}" == "--skip-bootstrap" ]]; then
    skip_bootstrap=1
    shift
fi
(( $# == 0 )) || die "usage: $0 [--skip-bootstrap]"
if (( skip_bootstrap == 0 )); then
    bash "$REPO_ROOT/scripts/bootstrap-linux.sh"
fi

configure_java_proxy
write_local_properties
bash "$REPO_ROOT/scripts/sync-submodules.sh"
bash "$REPO_ROOT/scripts/prepare-usvg-linux.sh"
python3 "$REPO_ROOT/scripts/test_project_config.py"
python3 "$REPO_ROOT/scripts/test_push_test_cases.py"
python3 "$REPO_ROOT/scripts/test_media_player_gate.py"
python3 "$REPO_ROOT/scripts/test_linux_host_bootstrap.py"
python3 "$REPO_ROOT/scripts/test_mesa_upgrade.py"
bash "$REPO_ROOT/scripts/test-package-identity-linux.sh"
bash "$REPO_ROOT/scripts/test-package-requests-linux.sh"
bash "$REPO_ROOT/scripts/test-guest-init-linux.sh"
bash "$REPO_ROOT/scripts/test-proot-seccomp-linux.sh"

require_file "$ANDROID_SDK_ROOT/platforms/android-36/android.jar"
require_file "$ANDROID_SDK_ROOT/build-tools/35.0.0/aapt2"
require_file "$ANDROID_NDK_HOME/source.properties"
require_command cargo-ndk
require_command cargo-zigbuild
cargo +1.88.0 ndk --version | grep -q '^cargo-ndk 4\.1\.2$' || \
    die "cargo-ndk must be 4.1.2"
"$CARGO_HOME/bin/cargo-zigbuild" --version | grep -q '^cargo-zigbuild 0\.23\.0$' || \
    die "cargo-zigbuild must be 0.23.0"

(
    cd "$REPO_ROOT/native"
    cargo +1.88.0 fmt --all -- --check
    cargo +1.88.0 test --workspace \
        --exclude wayland-core \
        --exclude host-renderer \
        --exclude native-bridge \
        --exclude guest-shm-client \
        --exclude guest-window-probe
)

bash "$REPO_ROOT/scripts/test-window-close-linux.sh"
bash "$REPO_ROOT/scripts/test-renderer-sync-linux.sh"

# This production policy is dependency-free; test it even though the Android compositor crate
# is excluded from the host workspace suite above.
mkdir -p "$REPO_ROOT/tmp/stop-barrier-tests"
rustc +1.88.0 --edition=2021 --test "$REPO_ROOT/native/crates/wayland-core/src/stop_barrier.rs" \
    -o "$REPO_ROOT/tmp/stop-barrier-tests/host"
"$REPO_ROOT/tmp/stop-barrier-tests/host"

gradle_home="$TOOLS_DIR/gradle-home"
mkdir -p "$gradle_home"
(
    cd "$REPO_ROOT/SpatialStudio"
    GRADLE_USER_HOME="$gradle_home" bash ./gradlew \
        clean assembleDebug test testDebugUnitTest checkModuleBoundaries \
        --console=plain
)

# assembleDebug above prepares the libalpm build domain for production paging tests.
bash "$REPO_ROOT/scripts/test-package-pages-linux.sh"

# buildMesa above ensures the locked tarball exists on a fresh checkout.
python3 "$REPO_ROOT/scripts/test_mesa_kgsl_poll.py"

so="$CARGO_TARGET_DIR/aarch64-linux-android/release/libspatial_native.so"
readelf_bin="$(ndk_bin llvm-readelf)"
require_file "$so"
elf_header="$($readelf_bin -h "$so")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "JNI library is not AArch64"
while IFS= read -r load; do
    [[ "$load" =~ 0x4000[[:space:]]*$ ]] || die "LOAD segment alignment != 0x4000: $load"
done < <("$readelf_bin" -l "$so" | grep -E '^[[:space:]]*LOAD')
bash "$REPO_ROOT/scripts/verify-jni-exports.sh" "$so"

apk="$REPO_ROOT/SpatialStudio/app/build/outputs/apk/debug/app-debug.apk"
require_file "$apk"
require_command unzip
mapfile -t apk_entries < <(unzip -Z1 "$apk")
declare -A apk_entry_set=()
unexpected_abis=()
for entry in "${apk_entries[@]}"; do
    apk_entry_set["$entry"]=1
    if [[ "$entry" == lib/* && "$entry" != lib/arm64-v8a/* ]]; then
        unexpected_abis+=("$entry")
    fi
done
(( ${#unexpected_abis[@]} == 0 )) || \
    die "APK contains non-arm64-v8a native libraries: ${unexpected_abis[*]}"
for entry in \
    assets/rootfs/rootfs-manifest.json \
    assets/xkb.tar.zst \
    assets/gpu-mesa.tar.zst \
    assets/guest-base.tar.zst \
    assets/guest-base-manifest.json \
    assets/guest-bin/package-service; do
    [[ -n "${apk_entry_set[$entry]:-}" ]] || die "APK asset missing: $entry"
done
unzip -p "$apk" assets/guest-base-manifest.json | python3 -c '
import json
import sys

manifest = json.load(sys.stdin)
required = {"archlinux-appstream-data"}
packages = set(manifest.get("packages", []))
missing = sorted(required - packages)
if missing:
    raise SystemExit(f"guest-base manifest missing required packages: {missing}")
for field in ("recipeSha256", "rootfsAssetSha256"):
    value = manifest.get(field, "")
    if len(value) != 64:
        raise SystemExit(f"guest-base manifest missing valid {field}")
'
log "BUILD OK: $apk"
