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
