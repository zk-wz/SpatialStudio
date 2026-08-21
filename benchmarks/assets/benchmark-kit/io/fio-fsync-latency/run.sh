#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command fio io fio-fsync-latency
file="$KIT_DIR/work/fio-fsync.bin"
json="$RESULT_DIR/raw/fio-fsync.json"
fio --name=fsync --filename="$file" --size="$FIO_SIZE" --rw=write --bs=4k \
    --ioengine=psync --direct=0 --fsync=1 --time_based=1 --runtime="$BENCH_SECONDS" \
    --output-format=json --output="$json"
while IFS=$'\t' read -r metric value unit direction; do
    emit_metric io fio-fsync-latency "$metric" "$value" "$unit" "$direction" OK "size=$FIO_SIZE; bs=4k; fsync=1"
done < <(python - "$json" <<'PY'
import json, sys
j=json.load(open(sys.argv[1]))["jobs"][0]
w=j["write"]
print("write_iops", w["iops"], "IOPS", "higher", sep="\t")
lat=j.get("sync", {}).get("lat_ns", w.get("clat_ns", {}))
print("fsync_latency_mean", lat.get("mean", 0), "ns", "lower", sep="\t")
print("fsync_latency_p95", lat.get("percentile", {}).get("95.000000", 0), "ns", "lower", sep="\t")
PY
)
rm -f "$file"
