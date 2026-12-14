#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
found=0
output="$RESULT_DIR/raw/gpu-info.txt"
{
    echo "WAYLAND_DISPLAY=${WAYLAND_DISPLAY:-}"
    echo "XDG_RUNTIME_DIR=${XDG_RUNTIME_DIR:-}"
    echo "MESA_LOADER_DRIVER_OVERRIDE=${MESA_LOADER_DRIVER_OVERRIDE:-}"
    echo "VK_DRIVER_FILES=${VK_DRIVER_FILES:-${VK_ICD_FILENAMES:-}}"
} > "$output"
if command -v vulkaninfo >/dev/null; then
    if vulkaninfo --summary >> "$output" 2>&1; then found=1; else echo 'vulkaninfo: unavailable' >> "$output"; fi
fi
if command -v glxinfo >/dev/null && [[ -n ${DISPLAY:-} ]]; then
    if glxinfo -B >> "$output" 2>&1; then found=1; else echo 'glxinfo: unavailable' >> "$output"; fi
fi
if command -v eglinfo >/dev/null; then
    if eglinfo -B >> "$output" 2>&1; then found=1; else echo 'eglinfo: unavailable' >> "$output"; fi
fi
if command -v vkmark >/dev/null && [[ -n ${WAYLAND_DISPLAY:-} ]]; then
    if winsys_dir=$(prepare_vkmark_wayland_winsys) &&
        vkmark --winsys-dir "$winsys_dir" --winsys wayland -L >> "$output" 2>&1; then
        found=1
    else
        echo 'vkmark device enumeration: unavailable' >> "$output"
    fi
fi
# eglinfo may successfully report the active Wayland renderer and then return
# non-zero for unrelated surfaceless/device platforms. Keep the valid renderer
# evidence instead of turning the whole target into SKIPPED.
if grep -Eqi '(^|[[:space:]])renderer:|deviceName|Device Name' "$output"; then found=1; fi
cat "$output"
if [[ $found -eq 0 ]]; then
    skip_target graphics gpu-info '未取得可用 GPU/驱动信息；检查显示会话和原始日志'
fi
emit_metric graphics gpu-info availability 1 boolean higher OK '驱动详情见 raw/gpu-info.txt'
