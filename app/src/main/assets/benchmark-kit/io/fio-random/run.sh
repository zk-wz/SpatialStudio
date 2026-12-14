#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command fio io fio-random
file="$KIT_DIR/work/fio-random.bin"
json="$RESULT_DIR/raw/fio-random.json"
direct=1
args=(--name=randrw --filename="$file" --size="$FIO_SIZE" --rw=randrw --rwmixread=70 --bs=4k --ioengine=psync --iodepth=1 --time_based=1 --runtime="$BENCH_SECONDS" --group_reporting=1 --output-format=json --output="$json")
fio "${args[@]}" --direct=1 || { direct=0; fio "${args[@]}" --direct=0; }
while IFS=$'\t' read -r metric value unit direction; do
    emit_metric io fio-random "$metric" "$value" "$unit" "$direction" OK "direct=$direct; size=$FIO_SIZE; bs=4k; mixread=70"
done < <(python - "$json" <<'PY'
import json, sys
j=json.load(open(sys.argv[1]))["jobs"][0]
for op in ("read", "write"):
    print(f"{op}_iops", j[op]["iops"], "IOPS", "higher", sep="\t")
    clat=j[op].get("clat_ns", {})
    p=clat.get("percentile", {}).get("95.000000", 0)
    print(f"{op}_clat_p95", p, "ns", "lower", sep="\t")
PY
)
rm -f "$file"
