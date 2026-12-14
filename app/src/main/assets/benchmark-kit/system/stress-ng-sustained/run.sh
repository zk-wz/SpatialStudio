#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command stress-ng system stress-ng-sustained
duration=$BENCH_SECONDS
[[ $PROFILE == standard && $duration -lt 60 ]] && duration=60
output=$(stress-ng --cpu "$(cpu_count)" --cpu-method all --timeout "${duration}s" --metrics-brief 2>&1)
printf '%s\n' "$output"
rate=$(awk '$1 == "stress-ng:" && $4 == "cpu" {print $(NF-1)}' <<< "$output" | tail -1)
if [[ ! $rate =~ ^[0-9]+([.][0-9]+)?$ ]]; then
    rate=$(awk '/cpu/ && /bogo ops/ {for(i=1;i<=NF;i++) if($i ~ /^[0-9]+([.][0-9]+)?$/) value=$i} END{print value}' <<< "$output")
fi
[[ $rate =~ ^[0-9]+([.][0-9]+)?$ ]] || skip_target system stress-ng-sustained 'stress-ng 输出格式无法解析；原始输出已保留'
emit_metric system stress-ng-sustained bogo_ops_per_second "$rate" bogo-ops/s higher OK "duration=${duration}s; workers=$(cpu_count)"
