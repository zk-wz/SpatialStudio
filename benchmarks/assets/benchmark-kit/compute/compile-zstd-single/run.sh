#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command make compute compile-zstd-single
archive="$KIT_DIR/.cache/sources/zstd-1.5.7.tar.gz"
[[ -f $archive ]] || skip_target compute compile-zstd-single '缺少固定 Zstd 1.5.7 源码；请先运行 install.sh'
for ((i=1; i<=BENCH_REPEATS; i++)); do
    work="$KIT_DIR/work/compile-zstd-single-$i"
    rm -rf "$work"
    mkdir -p "$work"
    tar -xzf "$archive" -C "$work"
    timer="$RESULT_DIR/raw/compile-zstd-single-$i.time"
    if [[ -x /usr/bin/time ]]; then
        /usr/bin/time -f '%e\t%U\t%S\t%M' -o "$timer" make -C "$work/zstd-1.5.7" -j1 zstd
        read -r elapsed user system rss < "$timer"
    else
        start_ns=$(date +%s%N)
        make -C "$work/zstd-1.5.7" -j1 zstd
        end_ns=$(date +%s%N)
        elapsed=$(awk -v start="$start_ns" -v end="$end_ns" 'BEGIN {printf "%.6f", (end-start)/1000000000}')
        rss=
    fi
    emit_metric compute compile-zstd-single wall_time "$elapsed" seconds lower OK "iteration=$i; jobs=1; source=zstd-1.5.7"
    [[ -z $rss ]] || emit_metric compute compile-zstd-single peak_rss "$rss" KiB lower OK "iteration=$i; jobs=1"
done
