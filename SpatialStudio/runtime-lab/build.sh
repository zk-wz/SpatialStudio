#!/usr/bin/env bash
set -eu
runtime="$1"
checker="$2"
destination="$3"
shift 3
out="$destination/arm64-v8a"
mkdir -p "$out"
cp "$checker" "$out/libchecker.so"
cp ../../native/target/aarch64-linux-android/release/libspatial_native.so ../../tools/xkbcommon-android/lib/libxkbcommon.so "$out/"
zig cc -target aarch64-linux-musl -static -O2 -Wall -Wextra -Werror -Wl,-z,max-page-size=16384 src/main/c/workload.c -o "$out/libworkload.so"
zig cc -target aarch64-linux-musl -static -O2 -Wall -Wextra -Werror -Wl,-z,max-page-size=16384 src/main/c/linkinterrupt.c -o "$out/liblinkinterrupt.so"
zig cc -target aarch64-linux-musl -static -fno-pie -O2 -Wall -Wextra -Werror -Wl,-z,max-page-size=16384 src/main/c/imagecase.c -o "$out/libimagecase.so"
cp "$runtime" "$out/"
zig cc -target aarch64-linux-gnu.2.38 -pthread -O2 -Wall -Wextra -Werror src/main/c/process.c -o "$out/libprocesscase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/terminal.c -o "$out/libterminal.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/socketcase.c -o "$out/libsocketcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/linkcase.c -o "$out/liblinkcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/modecase.c -o "$out/libmodecase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/peercase.c -o "$out/libpeercase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/shmcase.c -o "$out/libshmcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/msgcase.c -o "$out/libmsgcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/semcase.c -o "$out/libsemcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/soak.c -o "$out/libsoak.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/idcase.c -o "$out/libidcase.so"
zig cc -target aarch64-linux-gnu.2.38 -pthread -O2 -Wall -Wextra -Werror src/main/c/threadid.c -o "$out/libthreadid.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/pathcase.c -o "$out/libpathcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/resolvecase.c -o "$out/libresolvecase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/watchcase.c -o "$out/libwatchcase.so"
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror src/main/c/signalcase.c -o "$out/libsignalcase.so"
sysroot="$(pwd)/../../tools/arch-arm-sysroot"
libs="$sysroot/usr/lib"
cp "$libs/ld-linux-aarch64.so.1" "$out/libldguest.so"
cp "$libs/libc.so.6" "$out/libcguest.so"
cp "$libs/libgcc_s.so.1" "$out/libgccguest.so"

# The APK sysroot intentionally contains link inputs only. Test fixtures
# belong to the lab, not the APK producer or its GitHub Actions job.
archive=$(cd ../.. && PYTHONPATH=scripts python3 - <<'PY'
import json
from pathlib import Path
from lib.artifact import download

row = json.loads(Path('versions/rootfs-download.json').read_text())['artifact']
print(download(row, Path('downloads/archlinuxarm') / row['fileName'], verify_patch=True).resolve())
PY
)
if [[ $# == 2 ]]; then
    stage="$destination/../lab-guest"
    mkdir -p "$stage"
    tar -xf "$1" -C "$stage" ./usr/bin/udevadm ./usr/lib/systemd/libsystemd-shared-262.1-1.so ./usr/bin/bash ./usr/lib/libreadline.so.8.3
    cp "$stage/usr/bin/udevadm" "$out/libudevadm.so"
    cp "$stage/usr/bin/bash" "$out/libbash.so"
    cp "$stage/usr/lib/libreadline.so.8.3" "$out/libreadlineguest.so"
    systemd=libsystemd-shared-262.1-1.so
    cp "$stage/usr/lib/systemd/$systemd" "$out/"
    tar -xzf "$archive" --no-same-owner -C "$stage" ./usr/bin/find ./usr/lib/libncursesw.so.6.6
    cp "$stage/usr/lib/libncursesw.so.6.6" "$out/libncursesguest.so"
    cp "$libs/libm.so.6" "$out/libmguest.so"
    cp "$stage/usr/bin/find" "$out/libfind.so"
    cp "$2" "$out/librg.so"
else
    systemd=libsystemd-shared-261.2-1.so
    tar -xOzf "$archive" "./usr/lib/systemd/$systemd" > "$out/$systemd"
fi
zig cc -target aarch64-linux-gnu.2.38 -O2 -Wall -Wextra -Werror -Wl,--export-dynamic src/main/c/enumerate.c "$out/$systemd" -o "$out/libenumerate.so"
