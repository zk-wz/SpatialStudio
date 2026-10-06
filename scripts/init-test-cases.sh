#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATASET_DIR="$REPO_DIR/SpatialStudioTestCases"
SOURCE_DIR="$REPO_DIR/test-cases"
download_temporary=''

# shellcheck disable=SC1091
source "$REPO_DIR/scripts/lib/test-cases-common.sh"

if [[ "${1:-}" == --help || "${1:-}" == -h ]]; then
  printf '用法：scripts/init-test-cases.sh\n删除旧 SpatialStudioTestCases/，复制 test-cases/，逐条下载 .remote-files。\n'
  exit 0
fi
(($# == 0)) || { printf '不接受参数；用 --help 查看用法。\n' >&2; exit 2; }

for command in curl find sort cp sha256sum stat mktemp; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

[[ -d "$SOURCE_DIR" && ! -L "$SOURCE_DIR" ]] || { printf '缺少 Git 测试集目录 test-cases/。\n' >&2; exit 1; }
[[ ! -L "$DATASET_DIR" ]] || { printf 'SpatialStudioTestCases/ 不能是符号链接。\n' >&2; exit 1; }
[[ -z "$(find "$SOURCE_DIR" ! -type d ! -type f -print -quit)" ]] || {
  printf 'test-cases/ 只接受普通文件和目录。\n' >&2; exit 1;
}
validate_test_case_manifests "$SOURCE_DIR"
cleanup() { [[ -z "$download_temporary" ]] || rm -f -- "$download_temporary"; }
trap cleanup EXIT
rm -rf -- "$DATASET_DIR"
cp -a -- "$SOURCE_DIR" "$DATASET_DIR"

while IFS= read -r -d '' manifest; do
  while IFS=$'\t' read -r filename expected_size expected_sha url; do
    [[ -n "$filename" && "$filename" != \#* ]] || continue
    target="$(dirname "$manifest")/$filename"

    download_temporary="$(mktemp "$DATASET_DIR/.remote-download.XXXXXX")"
    printf '下载远程测试文件：%s\n' "$url"
    curl \
      --location \
      --fail \
      --show-error \
      --retry 3 \
      --connect-timeout 15 \
      --speed-limit 1024 \
      --speed-time 60 \
      --output "$download_temporary" \
      "$url"
    actual_size="$(stat -c %s "$download_temporary")"
    actual_sha="$(sha256sum "$download_temporary" | cut -d ' ' -f 1)"
    [[ "$actual_size" == "$expected_size" ]] || {
      printf '远程文件大小错误：期望 %s，实际 %s\n' "$expected_size" "$actual_size" >&2
      exit 1
    }
    [[ "$actual_sha" == "$expected_sha" ]] || {
      printf '远程文件 SHA-256 错误：期望 %s，实际 %s\n' "$expected_sha" "$actual_sha" >&2
      exit 1
    }
    mv -- "$download_temporary" "$target"
    download_temporary=''
    printf '已写入：%s\n' "${target#"$REPO_DIR/"}"
  done <"$manifest"
done < <(find "$DATASET_DIR" -type f -name "$TEST_CASE_REMOTE_MANIFEST" -print0 | sort -z)

printf '\n测试用例目录已就绪：%s\n' "${DATASET_DIR#"$REPO_DIR/"}"
find "$DATASET_DIR" -type f -printf '  %P\n' | sort
