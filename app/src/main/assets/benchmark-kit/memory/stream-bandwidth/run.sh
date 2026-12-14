#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
stream="$KIT_DIR/.cache/bin/stream"
[[ -x $stream ]] || skip_target memory stream-bandwidth '缺少 STREAM 二进制；请先运行 install.sh'
for ((i=1; i<=BENCH_REPEATS; i++)); do
    output=$(OMP_NUM_THREADS="$(cpu_count)" "$stream")
    printf '%s\n' "$output"
    for operation in Copy Scale Add Triad; do
        value=$(awk -v op="$operation:" '$1 == op {print $2}' <<< "$output")
        emit_metric memory stream-bandwidth "${operation,,}_bandwidth" "$value" MB/s higher OK "iteration=$i; array=10000000; ntimes=10"
    done
done
