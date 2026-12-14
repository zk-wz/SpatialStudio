#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
require_command fio io fio-sequential
file="$KIT_DIR/work/fio-sequential.bin"
write_json="$RESULT_DIR/raw/fio-sequential-write.json"
read_json="$RESULT_DIR/raw/fio-sequential-read.json"
direct=1
if ! fio --name=seqwrite --filename="$file" --size="$FIO_SIZE" --rw=write --bs=1m \
    --ioengine=psync --direct=1 --end_fsync=1 --output-format=json --output="$write_json"; then
    direct=0
    fio --name=seqwrite --filename="$file" --size="$FIO_SIZE" --rw=write --bs=1m \
        --ioengine=psync --direct=0 --end_fsync=1 --output-format=json --output="$write_json"
fi
fio --name=seqread --filename="$file" --size="$FIO_SIZE" --rw=read --bs=1m \
    --ioengine=psync --direct="$direct" --output-format=json --output="$read_json"
while IFS=$'\t' read -r op value; do
    emit_metric io fio-sequential "${op}_bandwidth" "$value" bytes/s higher OK "direct=$direct; size=$FIO_SIZE; bs=1m"
done < <(python - "$write_json" "$read_json" <<'PY'
import json, sys
for path, op in ((sys.argv[1], "write"), (sys.argv[2], "read")):
    print(op, json.load(open(path))["jobs"][0][op]["bw_bytes"], sep="\t")
PY
)
rm -f "$file"
