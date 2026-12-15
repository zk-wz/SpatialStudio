#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

library="${1:-$REPO_ROOT/native/target/aarch64-linux-android/release/libspatial_native.so}"
require_file "$library"
readelf_bin="$(ndk_bin llvm-readelf)"

# Smithay opens EGL lazily. A Linux SONAME won't show up in DT_NEEDED, but
# loading it aborts the Android compositor before the first window is created.
if LC_ALL=C grep -aFq 'libEGL.so.1' "$library"; then
    die 'Android compositor uses desktop libEGL.so.1; check the Smithay Android EGL patch'
fi

declare -a specs=(
    "$REPO_ROOT/SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/NativeBridge.kt|Java_com_zkwz_spatialstudio_NativeBridge_"
    "$REPO_ROOT/SpatialStudio/compositor-host/src/main/kotlin/com/zkwz/spatialstudio/compositor/CompositorNative.kt|Java_com_zkwz_spatialstudio_compositor_CompositorNative_"
)

mapfile -t symbols < <("$readelf_bin" --dyn-syms --wide "$library" | awk '{print $NF}')
declare -A exported_symbols=()
for symbol in "${symbols[@]}"; do
    [[ -n "$symbol" ]] && exported_symbols["$symbol"]=1
done
expected=0
missing=()
for spec in "${specs[@]}"; do
    source_file="${spec%%|*}"
    prefix="${spec#*|}"
    require_file "$source_file"
    while IFS= read -r method; do
        [[ -n "$method" ]] || continue
        expected=$((expected + 1))
        symbol="$prefix$method"
        if [[ -z "${exported_symbols[$symbol]:-}" ]]; then
            missing+=("$symbol")
        fi
    done < <(sed -nE 's/.*external[[:space:]]+fun[[:space:]]+(native[A-Za-z0-9_]+)[[:space:]]*\(.*/\1/p' "$source_file")
done

(( expected > 0 )) || die "no Kotlin external methods found"
if (( ${#missing[@]} > 0 )); then
    printf 'JNI exports missing from %s:\n' "$library" >&2
    printf '  %s\n' "${missing[@]}" >&2
    exit 1
fi
log "JNI EXPORTS OK: $expected Kotlin native methods found"
