#!/usr/bin/env bash
# 同一网络影片片段的分辨率/帧率对照；仅在初始化后的日常测试目录生成。
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
case "$HERE" in
  */SpatialStudioTestCases/videos/bbb-resolution-fps) ;;
  *) echo '请在 SpatialStudioTestCases/ 中运行，视频本体不写入 Git 测试集。' >&2; exit 2 ;;
esac
FFMPEG="${1:-ffmpeg}"
command -v "$FFMPEG" >/dev/null || { echo '需要 ffmpeg（含 libx264）；可传入项目内可执行文件绝对路径。' >&2; exit 2; }
cd "$HERE"
temporary=''
cleanup() { [[ -z "$temporary" ]] || rm -f -- "$temporary"; }
trap cleanup EXIT
printf '%s  %s\n' c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6 bbb-source-2160p60.mp4 | sha256sum -c -
"$FFMPEG" -version > encoder-version.txt
for spec in 1440:2560:60 1440:2560:30 1080:1920:60 1080:1920:30; do
  IFS=: read -r height width fps <<< "$spec"
  output="bbb-${height}p${fps}-60s.mp4"
  if [[ -e "$output" ]]; then
    [[ -f SHA256SUMS ]] || { echo '缺少 SHA256SUMS，拒绝复用已有文件。' >&2; exit 1; }
    expected="$(awk -v name="$output" '$2 == name {print $1}' SHA256SUMS)"
    [[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo "缺少校验项：$output" >&2; exit 1; }
    printf '%s  %s\n' "$expected" "$output" | sha256sum -c -
    echo "复用已校验文件：$output"
    continue
  fi
  mkdir -p "$HERE/../../../tmp"
  temporary="$(mktemp "$HERE/../../../tmp/bbb-encode.XXXXXX.mp4")"
  "$FFMPEG" -nostdin -hide_banner -v warning -y -ss 30 -i bbb-source-2160p60.mp4 -t 60 \
    -map 0:v:0 -map 0:a:0 -vf "fps=$fps,scale=$width:$height:flags=lanczos,setsar=1" \
    -c:v libx264 -preset veryfast -crf 20 -pix_fmt yuv420p -threads 8 \
    -g "$((fps * 2))" -keyint_min "$((fps * 2))" -sc_threshold 0 \
    -c:a aac -b:a 192k -ac 2 -ar 48000 -map_metadata -1 -movflags +faststart "$temporary"
  mv -n -- "$temporary" "$output"
  [[ ! -e "$temporary" ]] || { echo "目标被并发创建，停止：$output" >&2; exit 1; }
  temporary=''
done
echo '完成。60 fps 保留源帧率，30 fps 抽帧；不使用插帧或放大。'
echo '同一 FFmpeg 构建可用 SHA256SUMS 核对；不同编码器版本重建不保证逐字节相同。'
