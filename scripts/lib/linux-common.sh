#!/usr/bin/env bash

SCRIPT_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_LIB_DIR/../.." && pwd)"

TOOLS_DIR="$REPO_ROOT/tools"
DOWNLOADS_DIR="$REPO_ROOT/downloads"
# Host installations and caches remain shared with other projects. The isolated
# Arch build domain receives only the Android paths explicitly bound by its launcher.
if [[ "${REPO_DIR:-}" != /work ]]; then
    toolchain_values="$(python3 "$SCRIPT_LIB_DIR/project_config.py" toolchain-values)" || return "$?"
    mapfile -t toolchain_paths <<< "$toolchain_values"
    ANDROID_HOME="${toolchain_paths[0]}"
    ANDROID_SDK_ROOT="$ANDROID_HOME"
    ANDROID_NDK_HOME="${toolchain_paths[1]}"
    JAVA_HOME="${toolchain_paths[2]}"
    GRADLE_USER_HOME="${toolchain_paths[3]}"
    export ANDROID_HOME JAVA_HOME GRADLE_USER_HOME
    export PATH="$JAVA_HOME/bin:$ANDROID_SDK_ROOT/platform-tools:$PATH"
    unset toolchain_values toolchain_paths
fi
CARGO_HOME="${CARGO_HOME:-$HOME/.cargo}"
RUSTUP_HOME="${RUSTUP_HOME:-$HOME/.rustup}"
source "$SCRIPT_LIB_DIR/build-inputs.sh"
export RUSTUP_TOOLCHAIN="$(build_input rust.toolchain)"
CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$REPO_ROOT/native/target}"
if command -v zig >/dev/null 2>&1; then
    ZIG_DIR="$(dirname "$(command -v zig)")"
else
    ZIG_DIR="$HOME/.local/bin"
fi
TMPDIR="$REPO_ROOT/tmp"
ZIG_GLOBAL_CACHE_DIR="${ZIG_GLOBAL_CACHE_DIR:-$TOOLS_DIR/zig-cache-global}"

export REPO_ROOT TOOLS_DIR DOWNLOADS_DIR ANDROID_SDK_ROOT ANDROID_NDK_HOME ZIG_GLOBAL_CACHE_DIR
export CARGO_HOME RUSTUP_HOME CARGO_TARGET_DIR ZIG_DIR TMPDIR
export PATH="$CARGO_HOME/bin:$ZIG_DIR:$PATH"

log() {
    printf '[linux-build] %s\n' "$*"
}

die() {
    printf '[linux-build] ERROR: %s\n' "$*" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || die "required command missing: $1"
}

require_file() {
    [[ -f "$1" ]] || die "required file missing: $1"
}



download_file() {
    local url="$1"
    local path="$2"
    local sha256="${3:-}"
    mkdir -p "$(dirname "$path")"
    if [[ ! -f "$path" ]]; then
        log "downloading $url"
        curl --fail --retry 5 --retry-delay 3 -C - -L -o "$path.part" "$url"
        if [[ -n "$sha256" ]]; then
            printf '%s  %s\n' "$sha256" "$path.part" | sha256sum -c - || {
                rm -f -- "$path.part"
                die "SHA-256 mismatch: $url"
            }
        fi
        mv "$path.part" "$path"
    elif [[ -n "$sha256" ]]; then
        printf '%s  %s\n' "$sha256" "$path" | sha256sum -c - || die "SHA-256 mismatch: $path"
    fi
}

configure_java_proxy() {
    mkdir -p "$TMPDIR"
    if [[ " ${JAVA_TOOL_OPTIONS:-} " != *" -Djava.io.tmpdir="* ]]; then
        export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Djava.io.tmpdir=$TMPDIR"
    fi
    local proxy="${https_proxy:-${HTTPS_PROXY:-}}"
    [[ -n "$proxy" ]] || return 0
    local authority="${proxy#*://}"
    local host="${authority%%:*}"
    local port="${authority##*:}"
    [[ "$host" != "$authority" && "$port" =~ ^[0-9]+$ ]] || return 0
    local proxy_opts="-Dhttps.proxyHost=$host -Dhttps.proxyPort=$port -Dhttp.proxyHost=$host -Dhttp.proxyPort=$port -Dhttp.nonProxyHosts=localhost|127.*|[::1]"
    export GRADLE_OPTS="${GRADLE_OPTS:-} $proxy_opts"
    export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} $proxy_opts"
}

write_local_properties() {
    local props="$REPO_ROOT/SpatialStudio/local.properties"
    printf 'sdk.dir=%s\nspatial.ndk.path=%s\n' "$ANDROID_SDK_ROOT" "$ANDROID_NDK_HOME" > "$props"
}

ndk_bin() {
    local name="$1"
    local path="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/$name"
    [[ -x "$path" ]] || die "NDK tool missing: $path"
    printf '%s\n' "$path"
}

source "$SCRIPT_LIB_DIR/apply-patch.sh"
