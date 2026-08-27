#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="$REPO_DIR/test-cases-source"
ASSET_DIR="$REPO_DIR/scripts/assets"
ARCHIVE="$ASSET_DIR/test-cases-small.tar.gz"
CHECKSUM="$ARCHIVE.sha256"

for command in tar gzip sha256sum mktemp find; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

if [[ ! -d "$SOURCE_DIR" ]]; then
  if [[ ! -f "$ARCHIVE" ]]; then
    printf '缺少 %s；先运行 scripts/generate-test-case-samples.py。\n' "$SOURCE_DIR" >&2
    exit 1
  fi
  mkdir -p "$SOURCE_DIR"
  tar -xzf "$ARCHIVE" --no-same-owner --no-same-permissions -C "$SOURCE_DIR"
  printf '已从现有压缩包恢复可编辑源：%s\n' "${SOURCE_DIR#"$REPO_DIR/"}"
fi

required=(
  text/utf8-sample.txt
  documents/writer-sample.odt
  presentations/impress-sample.odp
  spreadsheets/calc-sample.ods
  pdf/layout-sample.pdf
  images/checker-gradient.png
)
for relative in "${required[@]}"; do
  [[ -f "$SOURCE_DIR/$relative" ]] || {
    printf '缺少必要小文件：%s\n' "$relative" >&2
    exit 1
  }
done

symlink="$(find "$SOURCE_DIR" -type l -print -quit)"
if [[ -n "$symlink" ]]; then
  printf '小文件源中禁止符号链接：%s\n' "$symlink" >&2
  exit 1
fi

mkdir -p "$REPO_DIR/tmp" "$ASSET_DIR"
temporary="$(mktemp "$REPO_DIR/tmp/test-cases-small.XXXXXX.tar.gz")"
cleanup() {
  if [[ -n "$temporary" ]]; then
    rm -f -- "$temporary"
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
mv -- "$temporary" "$ARCHIVE"
temporary=''
(
  cd "$ASSET_DIR"
  sha256sum "$(basename "$ARCHIVE")" >"$(basename "$CHECKSUM")"
)

printf '已生成：%s\n' "${ARCHIVE#"$REPO_DIR/"}"
printf 'SHA-256：'
cut -d ' ' -f 1 "$CHECKSUM"
