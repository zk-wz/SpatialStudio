#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATASET_DIR="$REPO_DIR/test-cases"
ASSET_DIR="$REPO_DIR/scripts/assets"
ARCHIVE="$ASSET_DIR/test-cases-small.tar.gz"
CHECKSUM="$ARCHIVE.sha256"
VIDEO_MANIFEST="$ASSET_DIR/test-cases-video.tsv"
FORCE_DOWNLOAD=0
SKIP_VIDEOS=0
download_temporary=''

usage() {
  cat <<'EOF'
用法：scripts/init-test-cases.sh [--force-download] [--skip-videos]

默认解压 Git 内的小文件压缩包，并下载、校验视频清单中的真实视频。
EOF
}

while (($#)); do
  case "$1" in
    --force-download) FORCE_DOWNLOAD=1 ;;
    --skip-videos) SKIP_VIDEOS=1 ;;
    -h|--help) usage; exit 0 ;;
    *) printf '未知参数：%s\n' "$1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

for command in curl tar sha256sum stat mktemp; do
  command -v "$command" >/dev/null 2>&1 || {
    printf '缺少命令：%s\n' "$command" >&2
    exit 1
  }
done

[[ -f "$ARCHIVE" ]] || { printf '缺少小文件压缩包：%s\n' "$ARCHIVE" >&2; exit 1; }
[[ -f "$CHECKSUM" ]] || { printf '缺少压缩包校验文件：%s\n' "$CHECKSUM" >&2; exit 1; }
[[ -f "$VIDEO_MANIFEST" ]] || { printf '缺少视频清单：%s\n' "$VIDEO_MANIFEST" >&2; exit 1; }

cleanup() {
  if [[ -n "$download_temporary" ]]; then
    rm -f -- "$download_temporary"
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

mkdir -p "$DATASET_DIR"
tar -xzf "$ARCHIVE" --no-same-owner --no-same-permissions -C "$DATASET_DIR"

if ((SKIP_VIDEOS == 0)); then
  while IFS=$'\t' read -r relative expected_size expected_sha url; do
    [[ -n "$relative" && "$relative" != \#* ]] || continue
    [[ "$relative" =~ ^[A-Za-z0-9._/-]+$ && "$relative" != /* && "/$relative/" != *'/../'* ]] || {
      printf '视频清单路径非法：%s\n' "$relative" >&2
      exit 1
    }
    target="$DATASET_DIR/$relative"
    mkdir -p "$(dirname "$target")"

    valid=0
    if ((FORCE_DOWNLOAD == 0)) && [[ -f "$target" ]]; then
      actual_size="$(stat -c %s "$target")"
      actual_sha="$(sha256sum "$target" | cut -d ' ' -f 1)"
      if [[ "$actual_size" == "$expected_size" && "$actual_sha" == "$expected_sha" ]]; then
        valid=1
        printf '复用已校验视频：%s\n' "$relative"
      fi
    fi
    if ((valid == 1)); then
      continue
    fi

    download_temporary="$(mktemp "$DATASET_DIR/.video-download.XXXXXX")"
    printf '下载真实视频：%s\n' "$url"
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
      printf '视频大小错误：期望 %s，实际 %s\n' "$expected_size" "$actual_size" >&2
      exit 1
    }
    [[ "$actual_sha" == "$expected_sha" ]] || {
      printf '视频 SHA-256 错误：期望 %s，实际 %s\n' "$expected_sha" "$actual_sha" >&2
      exit 1
    }
    mv -- "$download_temporary" "$target"
    download_temporary=''
    printf '已写入：%s\n' "${target#"$REPO_DIR/"}"
  done <"$VIDEO_MANIFEST"
fi

printf '\n测试用例目录已就绪：%s\n' "${DATASET_DIR#"$REPO_DIR/"}"
find "$DATASET_DIR" -type f -printf '  %P\n' | sort
