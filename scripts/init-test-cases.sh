#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATASET_DIR="$REPO_DIR/test-cases"
SOURCE_DIR="$REPO_DIR/test-cases-source"
ASSET_DIR="$REPO_DIR/scripts/assets"
ARCHIVE="$ASSET_DIR/test-cases.tar.gz"
CHECKSUM="$ARCHIVE.sha256"
FORCE_DOWNLOAD=0
SKIP_DOWNLOADS=0
download_temporary=''
source_temporary=''

# shellcheck disable=SC1091
source "$REPO_DIR/scripts/lib/test-cases-common.sh"

usage() {
  cat <<'EOF'
用法：scripts/init-test-cases.sh [--force-download] [--skip-downloads]

解压测试集，并下载各目录 .remote-files 中记录的大文件。
EOF
}

while (($#)); do
  case "$1" in
    --force-download) FORCE_DOWNLOAD=1 ;;
    --skip-downloads) SKIP_DOWNLOADS=1 ;;
    -h|--help) usage; exit 0 ;;
    *) printf '未知参数：%s\n' "$1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

for command in curl find sort tar sha256sum stat mktemp; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

[[ -f "$ARCHIVE" ]] || { printf '缺少测试集压缩包：%s\n' "$ARCHIVE" >&2; exit 1; }
[[ -f "$CHECKSUM" ]] || { printf '缺少压缩包校验文件：%s\n' "$CHECKSUM" >&2; exit 1; }

cleanup() {
  if [[ -n "$download_temporary" ]]; then
    rm -f -- "$download_temporary"
  fi
  if [[ -n "$source_temporary" ]]; then
    rm -rf -- "$source_temporary"
  fi
}
trap cleanup EXIT

(
  cd "$ASSET_DIR"
  sha256sum -c "$(basename "$CHECKSUM")"
)

while IFS= read -r entry; do
  [[ "$entry" != /* ]] || { printf '压缩包包含绝对路径：%s\n' "$entry" >&2; exit 1; }
  [[ "/$entry/" != *'/../'* ]] || { printf '压缩包路径越界：%s\n' "$entry" >&2; exit 1; }
done < <(tar -tzf "$ARCHIVE")

mkdir -p "$REPO_DIR/tmp"
if [[ ! -e "$SOURCE_DIR" ]]; then
  source_temporary="$(mktemp -d "$REPO_DIR/tmp/test-cases-source.XXXXXX")"
  tar -xzf "$ARCHIVE" --no-same-owner --no-same-permissions -C "$source_temporary"
  mv -- "$source_temporary" "$SOURCE_DIR"
  source_temporary=''
  printf '已生成可编辑测试集：%s\n' "${SOURCE_DIR#"$REPO_DIR/"}"
elif [[ ! -d "$SOURCE_DIR" ]]; then
  printf '测试集源路径不是目录：%s\n' "$SOURCE_DIR" >&2
  exit 1
else
  printf '保留现有可编辑测试集：%s\n' "${SOURCE_DIR#"$REPO_DIR/"}"
fi

mkdir -p "$DATASET_DIR"
tar -xzf "$ARCHIVE" --no-same-owner --no-same-permissions -C "$DATASET_DIR"
validate_test_case_manifests "$DATASET_DIR"

if ((SKIP_DOWNLOADS == 0)); then
  while IFS= read -r -d '' manifest; do
    while IFS=$'\t' read -r filename expected_size expected_sha url; do
      [[ -n "$filename" && "$filename" != \#* ]] || continue
      target="$(dirname "$manifest")/$filename"

      valid=0
      if ((FORCE_DOWNLOAD == 0)) && [[ -f "$target" ]]; then
        actual_size="$(stat -c %s "$target")"
        actual_sha="$(sha256sum "$target" | cut -d ' ' -f 1)"
        if [[ "$actual_size" == "$expected_size" && "$actual_sha" == "$expected_sha" ]]; then
          valid=1
          printf '复用已校验远程文件：%s\n' "${target#"$DATASET_DIR/"}"
        fi
      fi
      if ((valid == 1)); then
        continue
      fi

      download_temporary="$(mktemp "$DATASET_DIR/.remote-download.XXXXXX")"
      printf '下载远程测试文件：%s\n' "$url"
      curl \
        --location \
        --fail \
        --show-error \
        --retry 3 \
        --connect-timeout 15 \
        --max-time 300 \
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
fi

printf '\n测试用例目录已就绪：%s\n' "${DATASET_DIR#"$REPO_DIR/"}"
find "$DATASET_DIR" -type f -printf '  %P\n' | sort
