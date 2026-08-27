#!/usr/bin/env bash
source "$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)/lib/common.sh"
output="$RESULT_DIR/raw/system-info.txt"
{
    uname -a
    echo
    command -v lscpu >/dev/null && lscpu
    echo
    command -v free >/dev/null && free -b
    echo
    command -v df >/dev/null && df -B1 "$KIT_DIR"
    echo
    for path in /sys/class/thermal/thermal_zone*/temp /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq; do
        if [[ -r $path ]]; then
            printf '%s=' "$path"
            cat "$path" || true
        fi
    done
    true # Optional sysfs may be entirely hidden by PRoot/SELinux.
} | tee "$output"
emit_metric system system-info logical_cpus "$(cpu_count)" count higher OK '完整环境见 raw/system-info.txt'
memory=$(awk '/MemTotal:/ {print $2 * 1024}' /proc/meminfo 2>/dev/null || echo 0)
emit_metric system system-info memory_total "$memory" bytes higher OK '来自 /proc/meminfo'
