#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="$REPO_DIR/test-cases-source"
ASSET_DIR="$REPO_DIR/scripts/assets"
ARCHIVE="$ASSET_DIR/test-cases.tar.gz"
CHECKSUM="$ARCHIVE.sha256"
MAX_ARCHIVE_BYTES=$((50 * 1024 * 1024))

# shellcheck disable=SC1091
source "$REPO_DIR/scripts/lib/test-cases-common.sh"

for command in tar gzip sha256sum stat mktemp find sort; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

if [[ ! -d "$SOURCE_DIR" ]]; then
  printf '缺少 %s；先运行 scripts/init-test-cases.sh。\n' "$SOURCE_DIR" >&2
  exit 1
fi

symlink="$(find "$SOURCE_DIR" -type l -print -quit)"
if [[ -n "$symlink" ]]; then
  printf '小文件源中禁止符号链接：%s\n' "$symlink" >&2
  exit 1
fi
validate_test_case_manifests "$SOURCE_DIR" 1

mkdir -p "$REPO_DIR/tmp" "$ASSET_DIR"
temporary="$(mktemp "$REPO_DIR/tmp/test-cases.XXXXXX.tar.gz")"
checksum_temporary=''
cleanup() {
  if [[ -n "$temporary" ]]; then
    rm -f -- "$temporary"
  fi
  if [[ -n "$checksum_temporary" ]]; then
    rm -f -- "$checksum_temporary"
  fi
}
trap cleanup EXIT

tar \
  --sort=name \
  --mtime='UTC 2026-01-01' \
  --owner=0 \
  --group=0 \
  --numeric-owner \
  --format=ustar \
  -C "$SOURCE_DIR" \
  -cf - . | gzip -n >"$temporary"

tar -tzf "$temporary" >/dev/null
archive_size="$(stat -c %s "$temporary")"
archive_sha="$(sha256sum "$temporary" | cut -d ' ' -f 1)"
if ((archive_size > MAX_ARCHIVE_BYTES)); then
  printf '测试集压缩包过大：%s bytes，限制为 %s bytes；旧压缩包保持不变。\n' \
    "$archive_size" "$MAX_ARCHIVE_BYTES" >&2
  exit 1
fi

checksum_temporary="$(mktemp "$REPO_DIR/tmp/test-cases.XXXXXX.sha256")"
printf '%s  %s\n' "$archive_sha" "$(basename "$ARCHIVE")" >"$checksum_temporary"
mv -- "$temporary" "$ARCHIVE"
temporary=''
mv -- "$checksum_temporary" "$CHECKSUM"
checksum_temporary=''

printf '已生成：%s\n' "${ARCHIVE#"$REPO_DIR/"}"
printf '大小：%s bytes\n' "$archive_size"
printf 'SHA-256：%s\n' "$archive_sha"
