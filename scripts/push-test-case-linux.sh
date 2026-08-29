#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATASET_DIR="$REPO_DIR/test-cases"
ADB="$REPO_DIR/scripts/adb-linux.sh"
# shellcheck disable=SC1091
source "$REPO_DIR/scripts/lib/project-config.sh"
PKG='com.zkwz.spatialstudio'
SERIAL="$(project_config_get device.serial)"
INPUT_PATH="${1:-${LOCAL_PATH:-}}"
DRY_RUN=0

if [[ "$INPUT_PATH" == '--dry-run' ]]; then
  DRY_RUN=1
  INPUT_PATH="${2:-${LOCAL_PATH:-}}"
fi

if [[ -z "$INPUT_PATH" ]]; then
  printf '用法：LOCAL_PATH=test-cases/<文件或目录> scripts/push-test-case-linux.sh [--dry-run] [路径]\n' >&2
  exit 2
fi

for command in realpath tar mktemp; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

[[ -d "$DATASET_DIR" ]] || {
  printf '测试用例目录不存在；请先运行 ./scripts/init-test-cases.sh 生成测试用例。\n' >&2
  exit 1
}

if [[ "$INPUT_PATH" == /* ]]; then
  requested_path="$INPUT_PATH"
else
  requested_path="$REPO_DIR/$INPUT_PATH"
fi
[[ -e "$requested_path" ]] || {
  printf '指定测试用例不存在：%s\n' "$INPUT_PATH" >&2
  exit 1
}
source_path="$(realpath -e -- "$requested_path")"
dataset_path="$(realpath -e -- "$DATASET_DIR")"
[[ "$source_path" == "$dataset_path"/* ]] || {
  printf '只允许传输 test-cases/ 下的文件或子目录：%s\n' "$INPUT_PATH" >&2
  exit 1
}

relative="${source_path#"$dataset_path/"}"
guest_path="/home/spatialdesktop/SpatialStudioTestCases/$relative"
media_path="linux/home/SpatialStudioTestCases/$relative"

printf '本地路径：%s\n' "${source_path#"$REPO_DIR/"}"
printf 'Guest 路径：%s\n' "$guest_path"
printf '播放器 media_path：%s\n' "$media_path"

if ((DRY_RUN == 1)); then
  exit 0
fi

[[ -x "$ADB" ]] || { printf 'ADB 入口不存在或不可执行：%s\n' "$ADB" >&2; exit 1; }
mkdir -p "$REPO_DIR/tmp"
local_archive="$(mktemp "$REPO_DIR/tmp/test-case-transfer.XXXXXX.tar")"
remote_archive="/data/local/tmp/spatial-test-case-$PPID-$$.tar"
serial_args=()
if [[ -n "$SERIAL" ]]; then
  serial_args=(-s "$SERIAL")
fi

cleanup() {
  rm -f -- "$local_archive"
  "$ADB" "${serial_args[@]}" shell rm -f "$remote_archive" >/dev/null 2>&1 || true
}
trap cleanup EXIT

tar -C "$DATASET_DIR" -cf "$local_archive" "$relative"
"$ADB" "${serial_args[@]}" push "$local_archive" "$remote_archive"
"$ADB" "${serial_args[@]}" shell \
  "run-as $PKG sh -c 'mkdir -p files/linux/home/SpatialStudioTestCases && tar -xf $remote_archive -C files/linux/home/SpatialStudioTestCases'"
"$ADB" "${serial_args[@]}" shell \
  "run-as $PKG sh -c 'test -e \"files/$media_path\" && ls -ld \"files/$media_path\"'"

printf '传输完成。\n'
