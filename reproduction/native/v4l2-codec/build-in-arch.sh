#!/usr/bin/env bash
# Run through scripts/run-arch-linux.sh; paths are relative to the repository.
set -euo pipefail
cd /work
[[ $# == 3 ]] || { echo 'usage: build-in-arch.sh <guest-sysroot> <ffmpeg-prefix> <output-directory>' >&2; exit 2; }
for item in "$@"; do [[ "$item" != /* && "$item" != *..* ]] || exit 2; done
sysroot="/work/$1"
ffmpeg="/work/$2"
out="/work/$3"
[[ "$out" == /work/tmp/* || "$out" == /work/tools/* ]] || exit 2
llvm="${ANDROID_NDK_HOME:?run through scripts/run-arch-linux.sh}/toolchains/llvm/prebuilt/linux-x86_64/bin"
[[ -f "$sysroot/usr/include/linux/videodev2.h" && -f "$ffmpeg/usr/include/libavformat/avformat.h" ]] || exit 2
mkdir -p "$out"
gcc_dir=$(dirname "$(find /usr/lib/gcc/aarch64-linux-gnu -name crtbeginS.o -print -quit)")
[[ -f "$gcc_dir/crtbeginS.o" ]] || exit 2
cc=("$llvm/clang" --target=aarch64-linux-gnu --sysroot="$sysroot" --gcc-install-dir="$gcc_dir" -L"$sysroot/usr/lib" -B"$sysroot/usr/lib/" -O2 -Wall -Wextra)
"${cc[@]}" -Werror -fPIC -shared native/v4l2-codec/codec_device.c native/v4l2-codec/h264_dimensions.c -Wl,-soname,libspatial-v4l2.so.1 -o "$out/libspatial-v4l2.so.1"
wayland-scanner client-header /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml "$out/xdg-shell-client-protocol.h"
wayland-scanner private-code /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml "$out/xdg-shell-client-protocol.c"
"${cc[@]}" -I"$ffmpeg/usr/include" -I"$out" native/v4l2-codec/tests/video_consumer.c "$out/xdg-shell-client-protocol.c" "$out/libspatial-v4l2.so.1" -L"$ffmpeg/usr/lib" -Wl,-rpath,'$ORIGIN:/usr/lib/spatialstudio-codec' -lavformat -lavcodec -lavutil -lEGL -lGLESv2 -lwayland-client -lwayland-egl -pthread -o "$out/video-consumer"

"${cc[@]}" -Werror -fPIC -shared native/v4l2-codec/codec_device.c native/v4l2-codec/h264_dimensions.c native/v4l2-codec/posix_diagnostic.c -pthread -ldl -Wl,-soname,libspatial-v4l2-posix.so -o "$out/libspatial-v4l2-posix.so"
"${cc[@]}" -Werror -I"$ffmpeg/usr/include" native/v4l2-codec/tests/ffmpeg_consumer.c -L"$ffmpeg/usr/lib" -Wl,-rpath,'/usr/lib/spatialstudio-codec' -lavformat -lavcodec -lavutil -o "$out/ffmpeg-consumer"
"${cc[@]}" -Werror native/v4l2-codec/tests/ffmpeg_exec.c -o "$out/ffmpeg-exec"
"${cc[@]}" -Werror native/v4l2-codec/tests/consumer_preflight.c -o "$out/consumer-preflight"

"${cc[@]}" -Werror -I"$ffmpeg/usr/include" native/v4l2-codec/tests/stateful_consumer.c -L"$ffmpeg/usr/lib" -Wl,-rpath,'/usr/lib/spatialstudio-codec' -lavformat -lavcodec -lavutil -o "$out/stateful-consumer"
