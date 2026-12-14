#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
[[ -n ${WAYLAND_DISPLAY:-} ]] || skip_target graphics vkmark-turnip '缺少 WAYLAND_DISPLAY；请在 SpatialDesktop 图形会话内运行'
tool=
for candidate in vkmark-wayland vkmark; do
    if command -v "$candidate" >/dev/null; then tool=$candidate; break; fi
done
[[ -n $tool ]] || skip_target graphics vkmark-turnip '缺少 vkmark；请先运行 install.sh'
winsys_dir=$(prepare_vkmark_wayland_winsys) || skip_target graphics vkmark-turnip 'vkmark 包缺少 Wayland winsys 插件'
if [[ -n ${BENCH_VKMARK_COMMAND:-} ]]; then
    output=$(bash -c "$BENCH_VKMARK_COMMAND")
else
    output=$("$tool" --winsys-dir "$winsys_dir" --winsys wayland \
        --size 1920x1080 --present-mode fifo \
        -b "clear:duration=$BENCH_SECONDS" \
        -b "texture:duration=$BENCH_SECONDS" \
        -b "shading:duration=$BENCH_SECONDS")
fi
printf '%s\n' "$output"
score=$(awk '/vkmark Score:/ {print $NF}' <<< "$output" | tail -1)
[[ $score =~ ^[0-9]+([.][0-9]+)?$ ]] || skip_target graphics vkmark-turnip 'vkmark 未生成可解析分数；检查 raw 日志和 winsys'
device=$(awk -F': ' '/deviceName|Device name|Vulkan device/ {print $2; exit}' <<< "$output")
emit_metric graphics vkmark-turnip score "$score" points higher OK "tool=$tool; backend=Vulkan/Wayland; size=1920x1080; present=fifo; scenes=clear,texture,shading; expected_driver=Turnip; device=$device"
