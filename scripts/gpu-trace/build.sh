#!/usr/bin/env bash
set -euo pipefail
cd "${REPO_DIR:?run through the project Arch build entry}"
trace_output="$REPO_DIR/tmp/gpu-trace"
trace_sysroot="$REPO_DIR/tools/arch-arm-sysroot"
mkdir -p "$trace_output"
printf '%s  %s\n' eeb29ca7e56cfaa8e8a79538dcf834e3b18e501c31bef5145e959ea437cc4216 downloads/mesa/mesa-26.2.2.tar.xz | sha256sum -c -
tar -xf downloads/mesa/mesa-26.2.2.tar.xz -C "$trace_output" mesa-26.2.2/include mesa-26.2.2/src/freedreno/vulkan/msm_kgsl.h
trace_mesa="$trace_output/mesa-26.2.2"
aarch64-linux-gnu-gcc --sysroot="$trace_sysroot" -B"$trace_sysroot/usr/lib/" -std=c11 -O2 -fPIC -shared -Wall -Wextra -Werror -Wno-misleading-indentation -I"$trace_mesa/include" -I"$trace_mesa/src/freedreno/vulkan" scripts/gpu-trace/trace.c -o "$trace_output/libspatial_gpu_trace.so" -ldl -lpthread
cc -std=c11 -O1 -g -fPIC -shared -Wall -Wextra -Werror -Wno-misleading-indentation -I"$trace_mesa/include" -I"$trace_mesa/src/freedreno/vulkan" scripts/gpu-trace/trace.c -o "$trace_output/libspatial_gpu_trace-host.so" -ldl -lpthread
cc -std=c11 -O1 -g -Wall -Wextra -Werror -Wno-misleading-indentation -I"$trace_mesa/include" -I"$trace_mesa/src/freedreno/vulkan" scripts/gpu-trace/test_trace.c -o "$trace_output/test-trace-host" -ldl -lpthread
rm -f "$trace_output/test.jsonl" "$trace_output/rotate.jsonl" "$trace_output/rotate.jsonl.1" "$trace_output/rotate.jsonl.2"
SPATIAL_GPU_TRACE_FILE="$trace_output/test.jsonl" "$trace_output/test-trace-host"
SPATIAL_GPU_TRACE_FILE="$trace_output/rotate.jsonl" "$trace_output/test-trace-host" rotate
aarch64-linux-gnu-gcc --sysroot="$trace_sysroot" -B"$trace_sysroot/usr/lib/" -std=c11 -O1 -Wall -Wextra -Werror -Wno-misleading-indentation -I"$trace_mesa/include" -I"$trace_mesa/src/freedreno/vulkan" scripts/gpu-trace/test_trace.c -o "$trace_output/test-trace-aarch64" -ldl -lpthread
python3 scripts/gpu-trace/verify.py
aarch64-linux-gnu-gcc --sysroot="$trace_sysroot" -B"$trace_sysroot/usr/lib/" -std=c11 -O2 -Wall -Wextra -Werror -I"$trace_mesa/include" scripts/gpu-trace/probe.c -o "$trace_output/layer-probe-aarch64" -ldl
