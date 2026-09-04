#!/usr/bin/env bash

SCRIPT_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_LIB_DIR/../.." && pwd)"

TOOLS_DIR="$REPO_ROOT/tools"
DOWNLOADS_DIR="$REPO_ROOT/downloads"
ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$TOOLS_DIR/android-sdk}"
ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_SDK_ROOT/ndk/29.0.13599879}"
CARGO_HOME="${CARGO_HOME:-$TOOLS_DIR/cargo-home}"
RUSTUP_HOME="${RUSTUP_HOME:-$TOOLS_DIR/rustup-home}"
CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$REPO_ROOT/native/target}"
ZIG_DIR="$TOOLS_DIR/zig-linux"
MESON_VENV="$TOOLS_DIR/meson-venv-linux"
HOST_STATE_DIR="$TOOLS_DIR/host-state"
ANDROID_USER_HOME="$HOST_STATE_DIR/android"
XDG_CACHE_HOME="$HOST_STATE_DIR/cache"
XDG_CONFIG_HOME="$HOST_STATE_DIR/config"
XDG_DATA_HOME="$HOST_STATE_DIR/data"
ZIG_GLOBAL_CACHE_DIR="$HOST_STATE_DIR/zig-cache"
TMPDIR="$REPO_ROOT/tmp"

export REPO_ROOT TOOLS_DIR DOWNLOADS_DIR ANDROID_SDK_ROOT ANDROID_NDK_HOME
export CARGO_HOME RUSTUP_HOME CARGO_TARGET_DIR
export HOST_STATE_DIR ANDROID_USER_HOME
export XDG_CACHE_HOME XDG_CONFIG_HOME XDG_DATA_HOME ZIG_GLOBAL_CACHE_DIR
export TMPDIR
export PATH="$CARGO_HOME/bin:$ZIG_DIR:$MESON_VENV/bin:$ANDROID_SDK_ROOT/platform-tools:$PATH"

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

sha256_check() {
    local expected="$1"
    local path="$2"
    printf '%s  %s\n' "$expected" "$path" | sha256sum -c - >/dev/null
}

download_file() {
    local url="$1"
    local path="$2"
    local sha256="${3:-}"
    mkdir -p "$(dirname "$path")"
    if [[ ! -f "$path" ]]; then
        log "downloading $url"
        curl --retry 5 --retry-delay 3 -C - -L -o "$path" "$url"
    fi
    if [[ -n "$sha256" ]]; then
        sha256_check "$sha256" "$path" || die "SHA-256 mismatch: $path"
    fi
}

configure_java_proxy() {
    local java_state_opts
    mkdir -p \
        "$ANDROID_USER_HOME" \
        "$XDG_CACHE_HOME" \
        "$XDG_CONFIG_HOME" \
        "$XDG_DATA_HOME" \
        "$ZIG_GLOBAL_CACHE_DIR" \
        "$HOST_STATE_DIR/java-home" \
        "$HOST_STATE_DIR/java-user-prefs" \
        "$HOST_STATE_DIR/java-system-prefs" \
        "$TMPDIR"
    java_state_opts="-XX:-UsePerfData -XX:+PerfDisableSharedMem -Duser.home=$HOST_STATE_DIR/java-home -Djava.io.tmpdir=$TMPDIR -Djava.util.prefs.userRoot=$HOST_STATE_DIR/java-user-prefs -Djava.util.prefs.systemRoot=$HOST_STATE_DIR/java-system-prefs"
    if [[ " ${JAVA_TOOL_OPTIONS:-} " != *" -Djava.util.prefs.userRoot="* ]]; then
        export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} $java_state_opts"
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
    printf 'sdk.dir=%s\n' "$ANDROID_SDK_ROOT" > "$props"
}

ndk_bin() {
    local name="$1"
    local path="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/$name"
    [[ -x "$path" ]] || die "NDK tool missing: $path"
    printf '%s\n' "$path"
}

source "$SCRIPT_LIB_DIR/apply-patch.sh"
