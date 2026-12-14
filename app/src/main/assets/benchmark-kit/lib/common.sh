#!/usr/bin/env bash
set -euo pipefail

KIT_DIR=${BENCH_KIT_DIR:-$(CDPATH= cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)}
PROFILE=${BENCH_PROFILE:-standard}
RESULT_DIR=${BENCH_RESULT_DIR:?BENCH_RESULT_DIR is required}
METRICS_FILE=${BENCH_METRICS_FILE:?BENCH_METRICS_FILE is required}
mkdir -p "$RESULT_DIR/raw" "$KIT_DIR/work"

case "$PROFILE" in
    smoke) BENCH_SECONDS=2; BENCH_REPEATS=1; FIO_SIZE=32m ;;
    quick) BENCH_SECONDS=10; BENCH_REPEATS=2; FIO_SIZE=128m ;;
    standard) BENCH_SECONDS=30; BENCH_REPEATS=3; FIO_SIZE=512m ;;
    soak) BENCH_SECONDS=120; BENCH_REPEATS=5; FIO_SIZE=1g ;;
    *) echo "未知 BENCH_PROFILE: $PROFILE" >&2; exit 64 ;;
esac

safe_note() { printf '%s' "$1" | tr '\t\r\n' '   '; }

emit_metric() {
    local category=$1 target=$2 metric=$3 value=$4 unit=$5 direction=$6
    local status=${7:-OK} note=${8:-}
    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
        "$(date -u +%FT%TZ)" "$category" "$target" "$metric" "$value" "$unit" \
        "$direction" "$status" "$(safe_note "$note")" >> "$METRICS_FILE"
}

skip_target() {
    emit_metric "$1" "$2" availability 0 boolean higher SKIPPED "$3"
    echo "SKIPPED: $3"
    exit 0
}

require_command() {
    command -v "$1" >/dev/null || skip_target "$2" "$3" "缺少命令 $1；请先运行 install.sh"
}

cpu_count() {
    local count
    count=$(getconf _NPROCESSORS_ONLN 2>/dev/null || nproc 2>/dev/null || echo 1)
    [[ $count =~ ^[1-9][0-9]*$ ]] || count=1
    printf '%s\n' "$count"
}

prepare_vkmark_wayland_winsys() {
    local plugin=
    for candidate in /usr/lib/vkmark/wayland.so /usr/lib64/vkmark/wayland.so; do
        if [[ -f $candidate ]]; then plugin=$candidate; break; fi
    done
    [[ -n $plugin ]] || return 1
    local isolated="$KIT_DIR/.cache/vkmark-winsys"
    mkdir -p "$isolated"
    cp -f "$plugin" "$isolated/wayland.so"
    printf '%s\n' "$isolated"
}
