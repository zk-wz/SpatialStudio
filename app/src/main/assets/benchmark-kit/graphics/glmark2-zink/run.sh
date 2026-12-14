#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
[[ -n ${WAYLAND_DISPLAY:-} ]] || skip_target graphics glmark2-zink '缺少 WAYLAND_DISPLAY；请在 SpatialDesktop 图形会话内运行'
tool=
for candidate in glmark2-wayland glmark2-es2-wayland glmark2; do
    if command -v "$candidate" >/dev/null; then tool=$candidate; break; fi
done
[[ -n $tool ]] || skip_target graphics glmark2-zink '缺少 glmark2；请先运行 install.sh'
output=$(MESA_LOADER_DRIVER_OVERRIDE=zink "$tool" --size 1920x1080 --swap-mode fifo \
    -b "build:duration=$BENCH_SECONDS" \
    -b "texture:duration=$BENCH_SECONDS" \
    -b "shading:duration=$BENCH_SECONDS")
printf '%s\n' "$output"
score=$(awk '/glmark2 Score:/ {print $NF}' <<< "$output" | tail -1)
[[ $score =~ ^[0-9]+([.][0-9]+)?$ ]] || skip_target graphics glmark2-zink 'glmark2 未生成可解析分数；检查 raw 日志和实际渲染器'
renderer=$(awk -F': ' '/GL_RENDERER:/ {print $2; exit}' <<< "$output")
[[ ${renderer,,} != *llvmpipe* && ${renderer,,} != *softpipe* ]] || skip_target graphics glmark2-zink "检测到软件渲染器：$renderer"
emit_metric graphics glmark2-zink score "$score" points higher OK "tool=$tool; size=1920x1080; present=fifo; scenes=build,texture,shading; renderer=$renderer"
