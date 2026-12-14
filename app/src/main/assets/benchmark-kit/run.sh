#!/usr/bin/env bash
set -euo pipefail

KIT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
export BENCH_KIT_DIR=$KIT_DIR

usage() {
    cat <<'EOF'
用法：
  ./run.sh list
  ./run.sh target <分类/目标>
  ./run.sh category <分类>
  ./run.sh all
环境：BENCH_PROFILE=smoke|quick|standard|soak（默认 standard）
EOF
}

list_targets() {
    local category target
    for category in compute memory io graphics system; do
        while IFS= read -r target; do
            [[ -n $target && $target != \#* ]] && printf '%s/%s\n' "$category" "$target"
        done < "$KIT_DIR/$category/targets.txt"
    done
}

if [[ ${1:-} == list ]]; then
    list_targets
    exit 0
fi
[[ $# -ge 1 ]] || { usage; exit 64; }

RUN_ID=$(date -u +%Y%m%dT%H%M%SZ)-$(uname -m)-${BENCH_PROFILE:-standard}-$$
export BENCH_RESULT_DIR=${BENCH_RESULT_DIR:-$KIT_DIR/results/$RUN_ID}
export BENCH_METRICS_FILE=$BENCH_RESULT_DIR/metrics.tsv
mkdir -p "$BENCH_RESULT_DIR/raw"
printf 'timestamp\tcategory\ttarget\tmetric\tvalue\tunit\tdirection\tstatus\tnote\n' > "$BENCH_METRICS_FILE"

{
    echo "suite_version=$(tr -d '\r\n' < "$KIT_DIR/VERSION")"
    echo "profile=${BENCH_PROFILE:-standard}"
    echo "started_utc=$(date -u +%FT%TZ)"
    uname -a
    command -v lscpu >/dev/null && lscpu
    command -v free >/dev/null && free -h
    command -v pacman >/dev/null && pacman -Q fio sysbench stress-ng glmark2 vkmark 2>/dev/null || true
} > "$BENCH_RESULT_DIR/environment.txt"

run_target() {
    local spec=$1 category=${1%%/*} target=${1#*/}
    local script=$KIT_DIR/$category/$target/run.sh
    if [[ $spec == "$category" || ! -f $script ]]; then
        echo "未知测试目标：$spec" >&2
        return 64
    fi
    echo "==> $spec"
    if [[ ${BENCH_EMULATOR_ROUTING_ONLY:-0} == 1 && $spec != system/system-info ]]; then
        printf '%s\t%s\t%s\tavailability\t0\tboolean\thigher\tSKIPPED\t%s\n' \
            "$(date -u +%FT%TZ)" "$category" "$target" \
            'AArch64 容器 smoke 只验证目标路由；显式 run target 才执行工作负载' \
            >> "$BENCH_METRICS_FILE"
        echo 'SKIPPED: emulator routing-only smoke'
        return 0
    fi
    set +e
    bash "$script" 2>&1 | tee "$BENCH_RESULT_DIR/raw/${category}__${target}.log"
    local status=${PIPESTATUS[0]}
    set -e
    if [[ $status -ne 0 ]]; then
        printf '%s\t%s\t%s\tavailability\t0\tboolean\thigher\tFAILED\texit=%s; see raw log\n' \
            "$(date -u +%FT%TZ)" "$category" "$target" "$status" >> "$BENCH_METRICS_FILE"
    fi
    return 0
}

run_category() {
    local category=$1 target
    [[ -f $KIT_DIR/$category/targets.txt ]] || { echo "未知分类：$category" >&2; return 64; }
    while IFS= read -r target; do
        [[ -z $target || $target == \#* ]] || run_target "$category/$target"
    done < "$KIT_DIR/$category/targets.txt"
}

case $1 in
    target) [[ $# -eq 2 ]] || { usage; exit 64; }; run_target "$2" ;;
    category) [[ $# -eq 2 ]] || { usage; exit 64; }; run_category "$2" ;;
    all) for category in compute memory io graphics system; do run_category "$category"; done ;;
    *) usage; exit 64 ;;
esac

python "$KIT_DIR/lib/report.py" "$BENCH_RESULT_DIR"
echo "完成：$BENCH_RESULT_DIR"
