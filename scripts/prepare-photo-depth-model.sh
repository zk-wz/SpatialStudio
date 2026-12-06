#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
model_dir=downloads/da3-small
revision=0b6a7f3bf5595f9950b91389e0da3a0de130324c
mkdir -p "$model_dir"
for model_file in model.onnx model.onnx_data; do
    if [[ ! -f "$model_dir/$model_file" ]]; then
        curl -fL --retry 3 "https://huggingface.co/onnx-community/depth-anything-v3-small/resolve/$revision/onnx/$model_file" -o "$model_dir/$model_file.part"
        mv "$model_dir/$model_file.part" "$model_dir/$model_file"
    fi
done
archive="$model_dir/photo-depth-da3-$revision.zip"
python3 - "$model_dir" "$archive" <<'PY'
from pathlib import Path
from shutil import copyfileobj
import sys
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

model_dir, archive = map(Path, sys.argv[1:])
notices = Path('SpatialStudio/app/src/main/assets/photo-depth')
partial = archive.with_suffix('.zip.partial')
with ZipFile(partial, 'w') as bundle:
    for source in (model_dir / 'model.onnx', model_dir / 'model.onnx_data',
                   notices / 'LICENSE.txt', notices / 'NOTICE.txt'):
        entry = ZipInfo(source.name)
        entry.compress_type = ZIP_DEFLATED
        with source.open('rb') as data, bundle.open(entry, 'w') as output:
            copyfileobj(data, output, 1024 * 1024)
partial.replace(archive)
print(archive)
PY
