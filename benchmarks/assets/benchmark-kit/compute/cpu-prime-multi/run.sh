#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command sysbench compute cpu-prime-multi
threads=$(cpu_count)
for ((i=1; i<=BENCH_REPEATS; i++)); do
    output=$(sysbench cpu --threads="$threads" --time="$BENCH_SECONDS" --cpu-max-prime=20000 run)
    printf '%s\n' "$output"
    eps=$(awk '/events per second:/ {print $4}' <<< "$output")
    p95=$(awk '/95th percentile:/ {print $3}' <<< "$output")
    emit_metric compute cpu-prime-multi events_per_second "$eps" events/s higher OK "iteration=$i; threads=$threads"
    emit_metric compute cpu-prime-multi latency_p95 "$p95" ms lower OK "iteration=$i; threads=$threads"
done
